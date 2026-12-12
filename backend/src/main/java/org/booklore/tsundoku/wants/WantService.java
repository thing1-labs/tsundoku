package org.booklore.tsundoku.wants;

import lombok.extern.slf4j.Slf4j;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.entity.BookLoreUserEntity;
import org.booklore.repository.UserRepository;
import org.booklore.service.hardcover.HardcoverSyncSettingsService;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.booklore.tsundoku.discovery.OwnershipIndex;
import org.booklore.tsundoku.wants.WantDtos.*;
import org.booklore.tsundoku.wants.WantEntity.Formats;
import org.booklore.tsundoku.wants.WantEntity.Origin;
import org.booklore.tsundoku.wants.WantEntity.Status;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.function.Supplier;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tsundoku F3: the wishlist.
 *
 * <ul>
 *   <li><b>Want</b> (everyone): puts a book on your list. For a user who isn't an admin, this is
 *       also their request: it shows up in the admins' request list.</li>
 *   <li><b>Import</b> (everyone): adds your Hardcover "Want to Read" shelf as list-only entries,
 *       not requests; Want on one of them makes it a request.</li>
 *   <li><b>Get</b> (admins only): queues the book for acquisition (F4) and marks everyone's
 *       request for it as queued.</li>
 *   <li><b>Decline</b> (admins only): says no to the open requests for a book.</li>
 * </ul>
 * "In library" is never stored: it is worked out from the library each time a list is shown.
 */
@Slf4j
@Service
public class WantService {

    private final WantRepository wants;
    private final CatalogService catalog;
    private final AuthenticationService authenticationService;
    private final LocalLibrary localLibrary;
    private final UserRepository users;
    private final HardcoverSyncSettingsService hardcoverSyncSettings;
    private final TransactionTemplate tx;
    private final RequestSettings requestSettings;

    public WantService(WantRepository wants, CatalogService catalog, AuthenticationService authenticationService,
                       LocalLibrary localLibrary, UserRepository users, HardcoverSyncSettingsService hardcoverSyncSettings,
                       TransactionTemplate tx, RequestSettings requestSettings) {
        this.wants = wants;
        this.catalog = catalog;
        this.authenticationService = authenticationService;
        this.localLibrary = localLibrary;
        this.users = users;
        this.hardcoverSyncSettings = hardcoverSyncSettings;
        this.tx = tx;
        this.requestSettings = requestSettings;
    }

    /** The current user's want per catalogue id, plus (admins) how many others want each book. */
    public record Annotations(Map<String, WantEntity> mine, Map<String, Integer> openRequests) {
        public static final Annotations NONE = new Annotations(Map.of(), Map.of());
    }

    @Transactional(readOnly = true)
    public Annotations annotationsFor(BookLoreUser user, Collection<String> catalogIds) {
        if (user == null || catalogIds.isEmpty()) {
            return Annotations.NONE;
        }
        Map<String, WantEntity> mine = new HashMap<>();
        Map<String, Integer> open = new HashMap<>();
        boolean admin = isAdmin(user);
        for (WantEntity w : wants.findByCatalogIdIn(new HashSet<>(catalogIds))) {
            if (w.getUserId().equals(user.getId())) {
                mine.put(w.getCatalogId(), w);
            } else if (admin && w.getStatus() == Status.WANTED) {
                open.merge(w.getCatalogId(), 1, Integer::sum);
            }
        }
        return new Annotations(mine, open);
    }

    @Transactional(readOnly = true)
    public List<WantView> mine() {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        List<WantEntity> list = wants.findByUserIdOrderByCreatedAtDesc(user.getId());
        Map<String, OwnershipIndex.Owned> owned = owned(list);
        return list.stream().map(w -> view(w, owned.get(w.getCatalogId()))).toList();
    }

    /** Every user's wants, one row per book, open requests first. Admins only. */
    @Transactional(readOnly = true)
    public List<RequestView> requests() {
        requireAdmin();
        // List-only entries are nobody's request, so they don't reach the admins; arrived ones are history (hl-67n.13.2).
        List<WantEntity> all = wants.findAllByOrderByCreatedAtDesc().stream()
                .filter(w -> w.getStatus() != Status.LISTED && w.getStatus() != Status.ARRIVED).toList();
        Map<String, OwnershipIndex.Owned> owned = owned(all);
        Map<Long, BookLoreUserEntity> people = users.findAllById(all.stream().map(WantEntity::getUserId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(BookLoreUserEntity::getId, Function.identity()));
        Map<String, List<WantEntity>> byBook = all.stream()
                .collect(Collectors.groupingBy(WantEntity::getCatalogId, LinkedHashMap::new, Collectors.toList()));
        List<RequestView> out = new ArrayList<>();
        byBook.forEach((catalogId, ws) -> {
            WantEntity first = ws.getFirst();
            List<Requester> requesters = ws.stream().map(w -> {
                BookLoreUserEntity u = people.get(w.getUserId());
                String name = u == null ? "?" : (u.getName() != null && !u.getName().isBlank() ? u.getName() : u.getUsername());
                return new Requester(w.getId(), w.getUserId(), name, w.getFormats().name(), w.getStatus().name(), w.getNote(), w.getCreatedAt());
            }).toList();
            out.add(new RequestView(catalogId, first.getTitle(), splitAuthors(first.getAuthors()), first.getSeriesName(),
                    first.getSeriesPosition(), first.getImageUrl(), first.getReleaseYear(), overall(ws).name(), requesters,
                    ownedView(owned.get(catalogId))));
        });
        out.sort(Comparator.comparing((RequestView r) -> !r.status().equals(Status.WANTED.name())));
        return out;
    }

    // Not @Transactional: a new entry needs the book from the catalogue, which can wait on
    // Hardcover for many seconds; that lookup runs first and only the writes share a transaction.
    public WantView want(String catalogId, Formats formats) {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        Catalog.Book book = lookupUnlessListed(user.getId(), catalogId);
        return onceMoreIfDuplicate(() -> tx.execute(status -> {
            WantEntity w = wants.findByUserIdAndCatalogId(user.getId(), catalogId).orElseGet(() -> fromLookup(user.getId(), book));
            return saveWant(w, catalogId, formats);
        }));
    }

    /**
     * Wants the given books of a series (hl-67n.54). Only books of that series, and only where there is something to
     * ask: a book owned in this format, already wanted or queued, or declined is left as it is. Returns the new wants.
     */
    // Not @Transactional, for the same reason as want().
    public List<WantView> wantSeries(String seriesId, Set<String> catalogIds, Formats formats) {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        Formats asked = formats == null ? Formats.ANY : formats;
        List<Catalog.Book> books = current(catalog.series(seriesId)
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Series not found in the catalogue"))
                .value().entries().stream().map(Catalog.SeriesEntry::book)
                .filter(b -> catalogIds.contains(b.id())).toList());
        Map<String, OwnershipIndex.Owned> owned = localLibrary.indexForCurrentUser().match(books);
        return onceMoreIfDuplicate(() -> tx.execute(status -> {
            List<WantView> out = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (Catalog.Book b : books) {
                WantEntity existing = wants.findByUserIdAndCatalogId(user.getId(), b.id()).orElse(null);
                if (!seen.add(b.id()) || answers(owned.get(b.id()), asked)
                        || (existing != null && existing.getStatus() != Status.LISTED)) {
                    continue;
                }
                WantEntity w = existing == null ? fromBook(user.getId(), b) : existing;
                w.setFormats(asked);
                w.setStatus(Status.WANTED);
                approveIfAlreadyApproved(w, b.id());
                out.add(view(wants.save(w), owned.get(b.id())));
            }
            return out;
        }));
    }

    /**
     * The chosen series books as Hardcover has them now (hl-67n.107.2). The series entry is cached for up to a week and
     * can be wrong: D.O.D.O.'s carried its Russian title, so the library's English copy did not match and the book was
     * wanted again. One batched lookup; the series entry stands in only when Hardcover cannot be reached. The entry's
     * series and edition titles are kept, since the batch query asks for neither the same way.
     */
    private List<Catalog.Book> current(List<Catalog.Book> fromSeries) {
        List<Long> ids = fromSeries.stream().map(b -> HardcoverMapper.parseId(b.id()))
                .filter(OptionalLong::isPresent).map(OptionalLong::getAsLong).toList();
        if (ids.isEmpty()) {
            return fromSeries;
        }
        Map<String, Catalog.Book> fresh;
        try {
            fresh = catalog.booksByHardcoverIds(ids).stream()
                    .collect(Collectors.toMap(Catalog.Book::id, Function.identity(), (a, b) -> a));
        } catch (CatalogUnavailableException e) {
            log.warn("Series want: Hardcover unavailable, checking ownership with the cached series entries: {}", e.getMessage());
            return fromSeries;
        }
        return fromSeries.stream().map(b -> {
            Catalog.Book now = fresh.get(b.id());
            if (now == null) {
                return b;
            }
            List<String> editionTitles = new ArrayList<>(b.editionTitles());
            now.editionTitles().stream().filter(t -> !editionTitles.contains(t)).forEach(editionTitles::add);
            return new Catalog.Book(now.id(), now.title() == null ? b.title() : now.title(), now.subtitle(), now.description(),
                    now.imageUrl() == null ? b.imageUrl() : now.imageUrl(), now.releaseYear() == null ? b.releaseYear() : now.releaseYear(),
                    now.rating(), now.usersCount(), now.authors().isEmpty() ? b.authors() : now.authors(), b.series(),
                    now.compilation(), now.hasEbook(), now.hasAudiobook(), now.isbns(), now.url(), now.asins(), editionTitles,
                    now.languages());
        }).toList();
    }

    /** Whether what the library has is what was asked for: an ebook does not answer a request for the audiobook. */
    private static boolean answers(OwnershipIndex.Owned owned, Formats asked) {
        if (owned == null) {
            return false;
        }
        return switch (asked) {
            case ANY -> true;
            case BOTH -> owned.formats().containsAll(Set.of("EBOOK", "AUDIOBOOK"));
            default -> owned.formats().contains(asked.name());
        };
    }

    private WantView saveWant(WantEntity w, String catalogId, Formats formats) {
        Formats asked = formats == null ? Formats.ANY : formats;
        if (w.getStatus() == Status.QUEUED && !covers(w.getFormats(), asked) && !isAdmin(authenticationService.getAuthenticatedUser())) {
            // the approval was for another format: the new one has to be approved too
            w.setStatus(Status.WANTED);
            w.setDecidedAt(null);
            w.setDecidedBy(null);
        }
        w.setFormats(asked);
        if (w.getStatus() == Status.LISTED) {
            w.setStatus(Status.WANTED); // Want on a list-only entry makes it a request
        } else if (w.getStatus() == Status.ARRIVED) {
            // Asking again for a book that arrived (another format, or it was not the right book) is a new request.
            w.setStatus(Status.WANTED);
            w.setArrivedAt(null);
            w.setDecidedAt(null);
            w.setDecidedBy(null);
        } else if (w.getStatus() == Status.DECLINED) {
            // Asking again re-opens a declined request.
            w.setStatus(Status.WANTED);
            w.setDecidedAt(null);
            w.setDecidedBy(null);
            w.setNote(null);
        }
        if (w.getStatus() == Status.WANTED) {
            approveIfAlreadyApproved(w, catalogId);
        }
        w = wants.save(w);
        return view(w, owned(List.of(w)).get(catalogId));
    }

    /**
     * A late joiner: the book is already approved for someone else. If the admins allow it (on by default), the
     * new request is approved too, but only when that approval already covers the format asked for. Otherwise the
     * tool would fetch something no admin agreed to (an audiobook when only the ebook was approved).
     */
    private void approveIfAlreadyApproved(WantEntity w, String catalogId) {
        if (!requestSettings.approveLateJoiners()) {
            return;
        }
        wants.findByCatalogIdAndStatus(catalogId, Status.QUEUED).stream()
                .filter(q -> !q.getUserId().equals(w.getUserId()))
                .filter(q -> covers(q.getFormats(), w.getFormats()))
                .findFirst()
                .ifPresent(q -> {
                    w.setStatus(Status.QUEUED);
                    w.setDecidedBy(q.getDecidedBy());
                    w.setDecidedAt(Instant.now());
                    w.setNote(null);
                });
    }

    /** Whether an approval for {@code approved} already gets someone who asked for {@code asked} their book. */
    static boolean covers(Formats approved, Formats asked) {
        return asked == Formats.ANY || approved == Formats.BOTH || approved == asked;
    }

    @Transactional
    public void remove(long wantId) {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        WantEntity w = wants.findById(wantId).orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Wishlist entry not found"));
        if (!w.getUserId().equals(user.getId()) && !isAdmin(user)) {
            throw ApiError.FORBIDDEN.createException("That's someone else's wishlist entry");
        }
        wants.delete(w);
    }

    /** Admins: queue a book for acquisition. Adds it to the admin's own list and queues everyone's request. */
    // Not @Transactional, for the same reason as want().
    public WantView get(String catalogId, Formats formats) {
        BookLoreUser admin = requireAdmin();
        Catalog.Book book = lookupUnlessListed(admin.getId(), catalogId);
        return onceMoreIfDuplicate(() -> tx.execute(status -> queue(admin, catalogId, formats, book)));
    }

    private WantView queue(BookLoreUser admin, String catalogId, Formats formats, Catalog.Book book) {
        Instant now = Instant.now();
        WantEntity mine = wants.findByUserIdAndCatalogId(admin.getId(), catalogId).orElseGet(() -> fromLookup(admin.getId(), book));
        mine.setFormats(formats == null ? Formats.ANY : formats);
        mine.setStatus(Status.QUEUED);
        mine.setDecidedBy(admin.getId());
        mine.setDecidedAt(now);
        mine.setNote(null);
        mine = wants.save(mine);
        for (WantEntity w : wants.findByCatalogId(catalogId)) {
            if (!w.getId().equals(mine.getId()) && w.getStatus() != Status.QUEUED) {
                w.setStatus(Status.QUEUED);
                w.setDecidedBy(admin.getId());
                w.setDecidedAt(now);
                w.setNote(null);
            }
        }
        return view(mine, owned(List.of(mine)).get(catalogId));
    }

    /**
     * Admins: approve the open requests for several books (hl-67n.57). Unlike Get this adds nothing to the admin's
     * own list, and every requester keeps the format they asked for. Returns how many books had an open request.
     */
    @Transactional
    public int approve(Set<String> catalogIds) {
        BookLoreUser admin = requireAdmin();
        Instant now = Instant.now();
        Set<String> approved = new HashSet<>();
        for (WantEntity w : wants.findByCatalogIdIn(catalogIds)) {
            if (w.getStatus() == Status.WANTED) {
                w.setStatus(Status.QUEUED);
                w.setDecidedBy(admin.getId());
                w.setDecidedAt(now);
                w.setNote(null);
                approved.add(w.getCatalogId());
            }
        }
        return approved.size();
    }

    /**
     * Admins: decline the open requests for a book, with an optional note the requesters see. The admin's own request
     * is declined too: it is listed among the requests, and skipping it left Decline doing nothing (hl-67n.107.1).
     */
    @Transactional
    public int decline(String catalogId, String note) {
        BookLoreUser admin = requireAdmin();
        int n = 0;
        for (WantEntity w : wants.findByCatalogId(catalogId)) {
            if (w.getStatus() == Status.WANTED) {
                w.setStatus(Status.DECLINED);
                w.setDecidedBy(admin.getId());
                w.setDecidedAt(Instant.now());
                w.setNote(note == null || note.isBlank() ? null : note.trim().substring(0, Math.min(500, note.trim().length())));
                n++;
            }
        }
        return n;
    }

    /**
     * Adds the user's Hardcover "Want to Read" shelf to their list (their own Hardcover key), as
     * list-only entries. The shelf is read before the transaction: it is up to 500 books.
     */
    public ImportResult importHardcover() {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        String key = hardcoverSyncSettings.getSettingsForUserId(user.getId()).getHardcoverApiKey();
        List<Catalog.Book> shelf = catalog.wantToRead(key);
        return tx.execute(status -> addShelf(user, shelf));
    }

    private ImportResult addShelf(BookLoreUser user, List<Catalog.Book> shelf) {
        Map<String, OwnershipIndex.Owned> owned = localLibrary.indexForCurrentUser().match(shelf);
        Set<String> already = wants.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(WantEntity::getCatalogId).collect(Collectors.toSet());
        int added = 0;
        int inLibrary = 0;
        int onList = 0;
        for (Catalog.Book b : shelf) {
            if (already.contains(b.id())) {
                onList++;
            } else if (owned.containsKey(b.id())) {
                inLibrary++;
            } else {
                WantEntity w = fromBook(user.getId(), b);
                w.setOrigin(Origin.HARDCOVER);
                w.setStatus(Status.LISTED);
                wants.save(w);
                already.add(b.id());
                added++;
            }
        }
        log.info("Hardcover Want to Read import for user {}: {} on shelf, {} added, {} in library, {} already listed",
                user.getId(), shelf.size(), added, inLibrary, onList);
        return new ImportResult(shelf.size(), added, inLibrary, onList);
    }

    // ---- helpers -------------------------------------------------------------------------------

    /**
     * Two clicks at the same instant both find no entry and both insert one; the unique key on
     * (user, book) lets one through and fails the other (hl-67n.24). The failed one runs again in
     * a fresh transaction, finds the entry the first made and updates it, so both clicks succeed.
     */
    private static <T> T onceMoreIfDuplicate(Supplier<T> attempt) {
        try {
            return attempt.get();
        } catch (DataIntegrityViolationException e) {
            return attempt.get();
        }
    }

    /** The catalogue book, only when this user has no entry for it yet. Call outside a transaction. */
    private Catalog.Book lookupUnlessListed(long userId, String catalogId) {
        if (wants.findByUserIdAndCatalogId(userId, catalogId).isPresent()) {
            return null;
        }
        return catalog.book(catalogId)
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Book not found in the catalogue"))
                .value().book();
    }

    /** A new entry from the looked-up book; null means the entry existed before and was removed since. */
    private static WantEntity fromLookup(long userId, Catalog.Book book) {
        if (book == null) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The wishlist changed while saving; please try again");
        }
        return fromBook(userId, book);
    }

    private static WantEntity fromBook(long userId, Catalog.Book b) {
        Catalog.SeriesRef s = b.series().stream().filter(r -> r.position() != null).findFirst()
                .orElse(b.series().isEmpty() ? null : b.series().getFirst());
        String authors = b.authors().stream().map(Catalog.AuthorRef::name).collect(Collectors.joining("; "));
        return WantEntity.builder().userId(userId).catalogId(b.id())
                .title(cut(b.title() == null ? "(untitled)" : b.title(), 500))
                .authors(authors.isEmpty() ? null : cut(authors, 500))
                .seriesName(s == null ? null : cut(s.name(), 255)).seriesPosition(s == null ? null : s.position())
                .imageUrl(b.imageUrl() == null || b.imageUrl().length() > 1000 ? null : b.imageUrl())
                .releaseYear(b.releaseYear()).build();
    }

    /**
     * Copies the book's current title, authors and year from the catalogue onto the want (hl-67n.107). A field the
     * catalogue leaves empty keeps what the want has. Returns whether anything changed.
     */
    static boolean takeCurrent(WantEntity w, Catalog.Book current) {
        if (current == null) {
            return false;
        }
        WantEntity fresh = fromBook(w.getUserId(), current);
        boolean changed = false;
        if (current.title() != null && !fresh.getTitle().equals(w.getTitle())) {
            w.setTitle(fresh.getTitle());
            changed = true;
        }
        if (fresh.getAuthors() != null && !fresh.getAuthors().equals(w.getAuthors())) {
            w.setAuthors(fresh.getAuthors());
            changed = true;
        }
        if (fresh.getReleaseYear() != null && !fresh.getReleaseYear().equals(w.getReleaseYear())) {
            w.setReleaseYear(fresh.getReleaseYear());
            changed = true;
        }
        return changed;
    }

    private Map<String, OwnershipIndex.Owned> owned(List<WantEntity> list) {
        if (list.isEmpty()) {
            return Map.of();
        }
        return localLibrary.indexForCurrentUser().match(list.stream().map(WantService::catalogBook).distinct().toList());
    }

    /** A want as the catalogue book the ownership index matches. */
    static Catalog.Book catalogBook(WantEntity w) {
        return new Catalog.Book(w.getCatalogId(), w.getTitle(), null, null, null,
                w.getReleaseYear(), null, null, splitAuthors(w.getAuthors()).stream().map(a -> new Catalog.AuthorRef(null, a)).toList(),
                w.getSeriesName() == null ? List.of() : List.of(new Catalog.SeriesRef(null, w.getSeriesName(), w.getSeriesPosition())),
                false, null, null, List.of(), null);
    }

    private static WantView view(WantEntity w, OwnershipIndex.Owned owned) {
        return new WantView(w.getId(), w.getCatalogId(), w.getTitle(), splitAuthors(w.getAuthors()), w.getSeriesName(),
                w.getSeriesPosition(), w.getImageUrl(), w.getReleaseYear(), w.getFormats().name(), w.getStatus().name(),
                w.getOrigin().name(), w.getNote(), w.getCreatedAt(), w.getDecidedAt(), w.getArrivedAt(), ownedView(owned));
    }

    static OwnedView ownedView(OwnershipIndex.Owned owned) {
        return owned == null ? null : new OwnedView(owned.bookIds(), owned.formats());
    }

    /** WANTED while anyone still waits for an answer, else QUEUED if queued, else DECLINED. */
    private static Status overall(List<WantEntity> ws) {
        if (ws.stream().anyMatch(w -> w.getStatus() == Status.WANTED)) {
            return Status.WANTED;
        }
        return ws.stream().anyMatch(w -> w.getStatus() == Status.QUEUED) ? Status.QUEUED : Status.DECLINED;
    }

    private static List<String> splitAuthors(String authors) {
        return authors == null || authors.isBlank() ? List.of() : Arrays.stream(authors.split("; ")).toList();
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private BookLoreUser requireAdmin() {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        if (!isAdmin(user)) {
            throw ApiError.FORBIDDEN.createException("Only admins can do that");
        }
        return user;
    }

    static boolean isAdmin(BookLoreUser user) {
        return user != null && user.getPermissions() != null && user.getPermissions().isAdmin();
    }
}
