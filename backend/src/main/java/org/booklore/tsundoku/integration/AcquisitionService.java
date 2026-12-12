package org.booklore.tsundoku.integration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.exception.ApiError;
import org.booklore.model.entity.BookLoreUserEntity;
import org.booklore.repository.UserRepository;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.discovery.LanguageFilter;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.booklore.tsundoku.discovery.OwnershipIndex;
import org.booklore.tsundoku.integration.IntegrationDtos.*;
import org.booklore.tsundoku.wants.WantArrivals;
import org.booklore.tsundoku.wants.WantEntity;
import org.booklore.tsundoku.wants.WantEntity.Status;
import org.booklore.tsundoku.wants.WantRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The acquisition queue as tools see it, and what they report back (hl-67n.44).
 *
 * <p>The queue is every book with at least one want an admin has approved (QUEUED), one entry
 * per book however many people asked. Each requester is judged by their own libraries and
 * content restrictions; a book leaves the queue once no requester still lacks it, or once what
 * they lack is in some library already (that is a local copy, not a download). Reports
 * are kept per book and format: the latest as its status, and each change of state (or of message)
 * as history. Download progress only updates the status, so a tool reporting every few seconds
 * does not fill the history.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AcquisitionService {

    static final String API_VERSION = "1";

    private final WantRepository wants;
    private final AcquisitionRepository acquisitions;
    private final AcquisitionEventRepository events;
    private final IntegrationRepository integrations;
    private final UserRepository users;
    private final LocalLibrary localLibrary;
    private final DeliveryService deliveries;
    private final RequesterLanguages requesterLanguages;
    private final WantArrivals arrivals;
    private final Clock clock = Clock.systemUTC();

    public Ping ping(IntegrationPrincipal caller) {
        return new Ping(caller.name(), API_VERSION);
    }

    // Not @Transactional as a whole: the ownership index is cached and, on a miss, builds in its
    // own read-only transaction; holding a connection across that would cost the pool two.
    public Feed feed() {
        return new Feed(readQueue(null));
    }

    public QueuedBook book(String catalogId) {
        return readQueue(catalogId).stream().findFirst()
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Not in the queue"));
    }

    @Transactional
    public BookStatus report(IntegrationPrincipal caller, String catalogId, Report report) {
        if (wants.findByCatalogIdAndStatus(catalogId, Status.QUEUED).isEmpty()) {
            // removed from the queue meanwhile (unqueued, or everyone's want deleted): the tool drops it
            throw ApiError.GENERIC_NOT_FOUND.createException("Not in the queue");
        }
        Integer progress = report.state() == AcquisitionState.DOWNLOADING ? report.progress() : null;
        String message = blankToNull(report.message());
        String release = blankToNull(report.release());
        Instant now = clock.instant();

        String format = report.format() == null ? "" : report.format().name();
        if (!format.isEmpty()) {
            // a report that named no format covered the whole book; what it said is out of date now
            acquisitions.findById(new AcquisitionKey(catalogId, "")).ifPresent(acquisitions::delete);
        }

        AcquisitionEntity current = acquisitions.findById(new AcquisitionKey(catalogId, format)).orElse(null);
        boolean changed = current == null || current.getState() != report.state()
                || !Objects.equals(current.getMessage(), message) || !Objects.equals(current.getReleaseTitle(), release);
        if (current == null) {
            current = AcquisitionEntity.builder().catalogId(catalogId).format(format).build();
        }
        current.setState(report.state());
        current.setProgress(progress);
        current.setMessage(message);
        current.setReleaseTitle(release);
        current.setIntegrationId(caller.id());
        current.setUpdatedAt(now);
        acquisitions.save(current);
        if (report.state() == AcquisitionState.IMPORTED) {
            // the want leaves the list now, even when the book came inside a collection (hl-67n.13.2)
            arrivals.sweep(java.util.Set.of(catalogId));
        }
        if (report.state() == AcquisitionState.IMPORTED && blankToNull(report.file()) != null) {
            deliveries.delivered(report.file(), catalogId, caller.id(), now);
        }
        if (changed) {
            events.save(AcquisitionEventEntity.builder().catalogId(catalogId).format(format).integrationId(caller.id())
                    .state(report.state()).progress(progress).message(message).releaseTitle(release).createdAt(now).build());
            log.info("Acquisition of {} {}: {} (reported by '{}'){}", catalogId, format, report.state(), caller.name(),
                    message == null ? "" : ": " + message);
        }
        return status(current, Map.of(caller.id(), caller.name()));
    }

    /**
     * An admin asks for another try at a book whose download failed. The failed statuses are cleared, which tells the
     * tools to try it now rather than wait out their own pause; the history keeps the failure (hl-67n.55).
     */
    @Transactional
    public void retry(String catalogId) {
        List<AcquisitionEntity> failed = acquisitions.findByCatalogId(catalogId).stream()
                .filter(a -> a.getState() == AcquisitionState.FAILED).toList();
        if (failed.isEmpty()) {
            throw ApiError.GENERIC_NOT_FOUND.createException("No failed download for this book");
        }
        acquisitions.deleteAll(failed);
        log.info("Acquisition of {}: retry asked for", catalogId);
    }

    @Transactional(readOnly = true)
    public List<Event> history(String catalogId) {
        List<AcquisitionEventEntity> list = events.findByCatalogIdOrderByCreatedAtAscIdAsc(catalogId);
        Map<Long, String> names = integrationNames(list.stream().map(AcquisitionEventEntity::getIntegrationId).toList());
        return list.stream().map(e -> new Event(blankToNull(e.getFormat()), e.getState().name(), e.getProgress(), e.getMessage(), e.getReleaseTitle(),
                names.get(e.getIntegrationId()), e.getCreatedAt())).toList();
    }

    /** The latest reports for every book that has one, for the admins' requests page. */
    @Transactional(readOnly = true)
    public Map<String, List<BookStatus>> allStatuses() {
        List<AcquisitionEntity> list = acquisitions.findAll();
        return byBook(list);
    }

    /** The latest report per format of each book, the ebook first. */
    @Transactional(readOnly = true)
    public Map<String, List<BookStatus>> statuses(Collection<String> catalogIds) {
        if (catalogIds.isEmpty()) {
            return Map.of();
        }
        List<AcquisitionEntity> list = acquisitions.findByCatalogIdIn(new HashSet<>(catalogIds));
        return byBook(list);
    }

    // ---- helpers -------------------------------------------------------------------------------

    private List<QueuedBook> readQueue(String onlyCatalogId) {
        List<WantEntity> queued = onlyCatalogId == null
                ? wants.findByStatus(Status.QUEUED)
                : wants.findByCatalogIdAndStatus(onlyCatalogId, Status.QUEUED);
        if (queued.isEmpty()) {
            return List.of();
        }
        Map<String, List<WantEntity>> byBook = queued.stream()
                .collect(Collectors.groupingBy(WantEntity::getCatalogId, LinkedHashMap::new, Collectors.toList()));
        List<Catalog.Book> asked = byBook.values().stream().map(ws -> asCatalogBook(ws.getFirst())).toList();
        Map<String, OwnershipIndex.Owned> ownedAnywhere = localLibrary.indexForAllLibraries().match(asked);
        Map<Long, LocalLibrary.UserScope> scopes = localLibrary.scopesOf(queued.stream().map(WantEntity::getUserId).collect(Collectors.toSet()));
        Map<Long, Map<String, OwnershipIndex.Owned>> ownedByUser = new HashMap<>();
        scopes.forEach((userId, scope) -> ownedByUser.put(userId, localLibrary.indexFor(scope).match(asked)));
        Map<Long, BookLoreUserEntity> people = users.findAllById(queued.stream().map(WantEntity::getUserId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(BookLoreUserEntity::getId, Function.identity()));
        Map<String, List<BookStatus>> statuses = statuses(byBook.keySet());
        Map<Long, String> languages = new HashMap<>();
        for (RequesterLanguages.Row r : requesterLanguages.of(people.keySet())) {
            String code = LanguageFilter.normalize(r.getSettingValue());
            if (code != null) {
                languages.put(r.getUserId(), code);
            }
        }

        List<QueuedBook> out = new ArrayList<>();
        byBook.forEach((catalogId, ws) -> {
            Set<String> have = formats(ownedAnywhere.get(catalogId));
            // a requester who no longer exists has no libraries, so nothing is theirs; the
            // deleted user's want goes with them anyway
            List<Needs.Request> requests = ws.stream().map(w -> new Needs.Request(w.getFormats(),
                    formats(ownedByUser.getOrDefault(w.getUserId(), Map.of()).get(catalogId)))).toList();
            List<String> needs = Needs.toDownload(requests, have);
            if (needs.isEmpty()) {
                return; // nobody still lacks it, or a library has it already
            }
            WantEntity first = ws.getFirst();
            List<BookStatus> reports = statuses.getOrDefault(catalogId, List.of());
            Instant queuedAt = ws.stream().map(WantEntity::getDecidedAt).filter(Objects::nonNull).min(Comparator.naturalOrder())
                    .orElse(first.getCreatedAt());
            List<Requester> requesters = ws.stream().map(w -> new Requester(displayName(people.get(w.getUserId())),
                    w.getFormats().name(), w.getCreatedAt())).toList();
            WantEntity earliest = ws.stream().min(Comparator.comparing(WantEntity::getCreatedAt)).orElse(first);
            String language = languages.getOrDefault(earliest.getUserId(), LanguageFilter.DEFAULT_LANGUAGE);
            int colon = catalogId.indexOf(':');
            out.add(new QueuedBook(catalogId,
                    colon > 0 ? catalogId.substring(0, colon) : null,
                    colon > 0 ? catalogId.substring(colon + 1) : catalogId,
                    first.getTitle(), splitAuthors(first.getAuthors()),
                    first.getSeriesName() == null ? null : new Series(first.getSeriesName(), first.getSeriesPosition()),
                    first.getReleaseYear(), language, needs, new ArrayList<>(new TreeSet<>(have)), requesters, queuedAt,
                    newest(reports), reports));
        });
        out.sort(Comparator.comparing(QueuedBook::queuedAt).thenComparing(QueuedBook::id));
        return out;
    }

    private static Set<String> formats(OwnershipIndex.Owned owned) {
        return owned == null ? Set.of() : owned.formats();
    }

    private static Catalog.Book asCatalogBook(WantEntity w) {
        // the same shape WantService uses to ask "is this book in the library?"
        return new Catalog.Book(w.getCatalogId(), w.getTitle(), null, null, null, w.getReleaseYear(), null, null,
                splitAuthors(w.getAuthors()).stream().map(a -> new Catalog.AuthorRef(null, a)).toList(),
                w.getSeriesName() == null ? List.of() : List.of(new Catalog.SeriesRef(null, w.getSeriesName(), w.getSeriesPosition())),
                false, null, null, List.of(), null);
    }

    private Map<Long, String> integrationNames(Collection<Long> ids) {
        Set<Long> wanted = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (wanted.isEmpty()) {
            return Map.of();
        }
        return integrations.findAllById(wanted).stream().collect(Collectors.toMap(IntegrationEntity::getId, IntegrationEntity::getName));
    }

    private Map<String, List<BookStatus>> byBook(List<AcquisitionEntity> list) {
        Map<Long, String> names = integrationNames(list.stream().map(AcquisitionEntity::getIntegrationId).toList());
        return list.stream()
                .sorted(Comparator.comparing(AcquisitionEntity::getFormat).reversed())   // EBOOK, AUDIOBOOK, none
                .collect(Collectors.groupingBy(AcquisitionEntity::getCatalogId,
                        Collectors.mapping(a -> status(a, names), Collectors.toList())));
    }

    private static BookStatus newest(List<BookStatus> reports) {
        return reports.stream().max(Comparator.comparing(BookStatus::updatedAt)).orElse(null);
    }

    private static BookStatus status(AcquisitionEntity a, Map<Long, String> names) {
        return new BookStatus(blankToNull(a.getFormat()), a.getState().name(), a.getProgress(), a.getMessage(), a.getReleaseTitle(),
                names.get(a.getIntegrationId()), a.getUpdatedAt());
    }

    private static String displayName(BookLoreUserEntity u) {
        if (u == null) {
            return "?";
        }
        return u.getName() != null && !u.getName().isBlank() ? u.getName() : u.getUsername();
    }

    private static List<String> splitAuthors(String authors) {
        return authors == null || authors.isBlank() ? List.of() : Arrays.stream(authors.split("; ")).toList();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
