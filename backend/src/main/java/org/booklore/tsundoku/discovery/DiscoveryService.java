package org.booklore.tsundoku.discovery;

import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.ComicVineMapper;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.discovery.DiscoveryDtos.*;
import org.booklore.tsundoku.wants.WantDtos.OwnedView;
import org.booklore.tsundoku.wants.WantEntity;
import org.booklore.tsundoku.wants.WantService;
import org.springframework.stereotype.Service;

import java.time.Year;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;

/**
 * Tsundoku F2: author, series, book and search pages built from the catalogue, with each book
 * marked as in the library, on the user's wishlist, or neither.
 */
@Service
public class DiscoveryService {

    private final CatalogService catalog;
    private final CatalogLinkService links;
    private final LocalLibrary localLibrary;
    private final WantService wants;
    private final AuthenticationService authenticationService;

    public DiscoveryService(CatalogService catalog, CatalogLinkService links, LocalLibrary localLibrary, WantService wants,
                            AuthenticationService authenticationService) {
        this.catalog = catalog;
        this.links = links;
        this.localLibrary = localLibrary;
        this.wants = wants;
        this.authenticationService = authenticationService;
    }

    public Status status() {
        CatalogService.Status s = catalog.status();
        return new Status(s.provider(), s.configured(), s.dailyRemaining(), s.dailyResetAt());
    }

    public SearchPage search(String query) {
        if (query == null || query.trim().length() < 2) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Type at least two characters");
        }
        Cached<Catalog.SearchResults> r = catalog.search(query);
        Map<String, Long> local = links.localAuthorsFor(r.value().authors().stream().map(Catalog.Author::id).toList());
        List<AuthorHit> authors = r.value().authors().stream().map(a -> new AuthorHit(a, local.get(a.id()))).toList();
        return new SearchPage(authors, r.value().series(), annotate(r.value().books()), source(r));
    }

    public AuthorPage catalogAuthor(String catalogId) {
        return catalogAuthor(catalogId, null, null);
    }

    /** {@code language} and {@code international} override the user's saved choice for this request (hl-67n.25). */
    public AuthorPage catalogAuthor(String catalogId, String language, Boolean international) {
        return authorPage(catalogId, null, null, languageFilter(language, international));
    }

    public AuthorPage localAuthor(long localAuthorId) {
        return localAuthor(localAuthorId, null, null);
    }

    public AuthorPage localAuthor(long localAuthorId, String language, Boolean international) {
        CatalogLinkService.Resolution res = links.author(localAuthorId);
        LinkView link = new LinkView(res.catalogId(), res.catalogName(), res.chosenByUser(), res.found());
        if (!res.found()) {
            return new AuthorPage(null, localAuthorId, List.of(), List.of(), List.of(), 0, 0, link, null, Languages.NONE);
        }
        return authorPage(res.catalogId(), localAuthorId, link, languageFilter(language, international));
    }

    public SeriesPage catalogSeries(String catalogId) {
        return catalogSeries(catalogId, null, null);
    }

    public SeriesPage catalogSeries(String catalogId, String language, Boolean international) {
        return seriesPage(catalogId, null, languageFilter(language, international));
    }

    public SeriesPage localSeries(String seriesName) {
        return localSeries(seriesName, null, null);
    }

    public SeriesPage localSeries(String seriesName, String language, Boolean international) {
        CatalogLinkService.Resolution res = links.series(seriesName,
                LocalLibrary.visibleLibraries(authenticationService.getAuthenticatedUser()));
        LinkView link = new LinkView(res.catalogId(), res.catalogName(), res.chosenByUser(), res.found());
        if (!res.found()) {
            return new SeriesPage(null, List.of(), 0, 0, link, null, Languages.NONE);
        }
        return seriesPage(res.catalogId(), link, languageFilter(language, international));
    }

    private LanguageFilter languageFilter(String language, Boolean international) {
        return LanguageFilter.of(language, international, authenticationService.getAuthenticatedUser());
    }

    public List<Catalog.Series> seriesCandidates(String seriesName) {
        return links.seriesCandidates(seriesName, LocalLibrary.visibleLibraries(authenticationService.getAuthenticatedUser()));
    }

    public BookPage book(String catalogId) {
        Cached<Catalog.BookDetail> d = catalog.book(catalogId)
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Book not found in the catalogue"));
        return new BookPage(annotate(List.of(d.value().book())).getFirst(), d.value().editions(), source(d));
    }

    // ---- pages ---------------------------------------------------------------------------------

    private AuthorPage authorPage(String catalogId, Long localAuthorId, LinkView link, LanguageFilter filter) {
        Cached<Catalog.AuthorDetail> d = catalog.author(catalogId)
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Author not found in the catalogue"));
        if (localAuthorId == null) {
            localAuthorId = links.localAuthorsFor(List.of(catalogId)).get(catalogId);
        }
        List<BookView> all = annotate(d.value().works());
        List<BookView> views = filter.apply(all);
        List<BookView> collections = views.stream().filter(v -> v.book().compilation()).toList();
        int thisYear = Year.now(ZoneOffset.UTC).getValue();
        List<BookView> books = views.stream().filter(v -> !v.book().compilation()).toList();
        List<BookView> rarelyRead = books.stream().filter(v -> rarelyRead(v, thisYear)).toList();
        List<Group> groups = group(books.stream().filter(v -> !rarelyRead(v, thisYear)).toList(), catalogId);
        List<BookView> counted = groups.stream().flatMap(g -> g.books().stream())
                .filter(v -> !Announced.is(v.book(), thisYear)).toList();
        int owned = (int) counted.stream().filter(v -> v.owned() != null).count();
        int total = counted.size();
        return new AuthorPage(d.value().author(), localAuthorId, groups, collections, rarelyRead, owned, total, link,
                source(d), languages(filter, all, views));
    }

    private SeriesPage seriesPage(String catalogId, LinkView link, LanguageFilter filter) {
        Cached<Catalog.SeriesDetail> d = catalog.series(catalogId)
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Series not found in the catalogue"));
        List<Catalog.SeriesEntry> entries = d.value().entries();
        List<BookView> views = annotate(entries.stream().map(Catalog.SeriesEntry::book).toList());
        List<Entry> out = new ArrayList<>();
        int shown = 0;
        for (int i = 0; i < entries.size(); i++) {
            if (filter.shows(views.get(i))) {
                out.add(new Entry(entries.get(i).position(), views.get(i)));
                shown++;
            }
        }
        Languages languages = new Languages(filter.language(), filter.international(), views.size() - shown,
                LanguageFilter.counts(views));
        // one card per book: fold the catalogue's duplicate records and translations at the same number
        out = SamePosition.collapse(out, Entry::position, Entry::book, (e, v) -> new Entry(e.position(), v));
        // and translations split into volumes at made-up decimals next to the book they translate
        out = SamePosition.foldSplitVolumes(out, Entry::position, Entry::book, (e, v) -> new Entry(e.position(), v));
        // "You own 3 of 12" counts the main, whole-numbered entries once each.
        // Announced books are listed but not counted (hl-67n.111).
        Map<Float, Boolean> mainOwned = new TreeMap<>();
        int thisYear = Announced.thisYear();
        for (Entry e : out) {
            if (e.position() != null && e.position() == Math.floor(e.position())
                    && !Announced.is(e.book().book(), thisYear)) {
                mainOwned.merge(e.position(), e.book().owned() != null, Boolean::logicalOr);
            }
        }
        int ownedMain = (int) mainOwned.values().stream().filter(Boolean::booleanValue).count();
        return new SeriesPage(d.value().series(), out, ownedMain, mainOwned.size(), link,
                ComicVineMapper.isComicVine(catalogId) ? source("comicvine", d) : source(d), languages);
    }

    /**
     * Hardcover keeps records nobody has shelved: translations, stray duplicates, magazine issues
     * (44 such works for Stross and Simmons in the 11-21 series report). On an author's page they
     * go under their own fold, unless the library has the book, someone asked for it, or it is new.
     */
    static final int RARELY_READ_BELOW = 5;

    static boolean rarelyRead(BookView v, int thisYear) {
        Integer readers = v.book().usersCount();
        Integer year = v.book().releaseYear();
        return (readers == null || readers < RARELY_READ_BELOW) && v.owned() == null && v.want() == null
                && v.openRequests() == 0 && (year == null || year < thisYear - 1);
    }

    static List<Group> group(List<BookView> views) {
        return group(views, null);
    }

    /**
     * Series groups by popularity, books in reading order; standalones last, oldest first. On an
     * author's page (pageAuthorId set) a series that belongs to someone else does not make a group:
     * Stross's story in an Asaro anthology is not part of the Skolian Empire on his page.
     */
    static List<Group> group(List<BookView> views, String pageAuthorId) {
        Map<String, List<BookView>> bySeries = new LinkedHashMap<>();
        Map<String, Catalog.SeriesRef> refs = new HashMap<>();
        List<BookView> standalone = new ArrayList<>();
        for (BookView v : views) {
            Optional<Catalog.SeriesRef> s = primarySeries(v.book(), pageAuthorId);
            if (s.isPresent()) {
                bySeries.computeIfAbsent(s.get().id(), k -> new ArrayList<>()).add(v);
                refs.putIfAbsent(s.get().id(), new Catalog.SeriesRef(s.get().id(), s.get().name(), null));
            } else {
                standalone.add(v);
            }
        }
        Comparator<BookView> readingOrder = Comparator
                .comparing((BookView v) -> primarySeries(v.book(), pageAuthorId).map(Catalog.SeriesRef::position).orElse(null),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(v -> v.book().releaseYear(), Comparator.nullsLast(Comparator.naturalOrder()));
        List<Group> groups = new ArrayList<>();
        bySeries.forEach((id, list) -> {
            list.sort(readingOrder);
            Function<BookView, Float> position = v -> primarySeries(v.book(), pageAuthorId).map(Catalog.SeriesRef::position).orElse(null);
            List<BookView> once = SamePosition.collapse(list, position, v -> v, (v, merged) -> merged);
            once = SamePosition.foldSplitVolumes(once, position, v -> v, (v, merged) -> merged);
            groups.add(new Group(refs.get(id), once));
        });
        groups.sort(Comparator.comparingInt((Group g) -> g.books().stream()
                .mapToInt(v -> v.book().usersCount() == null ? 0 : v.book().usersCount()).sum()).reversed());
        if (!standalone.isEmpty()) {
            standalone.sort(Comparator.comparing((BookView v) -> v.book().releaseYear(), Comparator.nullsLast(Comparator.naturalOrder())));
            groups.add(new Group(null, standalone));
        }
        return groups;
    }

    /** The first series with a number, else the first series at all. */
    static Optional<Catalog.SeriesRef> primarySeries(Catalog.Book b) {
        return primarySeries(b, null);
    }

    /**
     * As above, among the series that name no author, or whose author is the page's author or one
     * of the book's own authors (Hardcover has duplicate author records, so the page's id alone
     * could drop someone's real series).
     */
    static Optional<Catalog.SeriesRef> primarySeries(Catalog.Book b, String pageAuthorId) {
        List<Catalog.SeriesRef> own = b.series().stream()
                .filter(s -> pageAuthorId == null || s.authorId() == null || s.authorId().equals(pageAuthorId)
                        || b.authors().stream().anyMatch(a -> s.authorId().equals(a.id())))
                .toList();
        return own.stream().filter(s -> s.position() != null).findFirst().or(() -> own.stream().findFirst());
    }

    private List<BookView> annotate(List<Catalog.Book> books) {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        Map<String, OwnershipIndex.Owned> owned = localLibrary.indexForCurrentUser().match(books);
        WantService.Annotations a = wants.annotationsFor(user, books.stream().map(Catalog.Book::id).toList());
        return books.stream().map(b -> {
            WantEntity w = a.mine().get(b.id());
            OwnershipIndex.Owned o = owned.get(b.id());
            return new BookView(b,
                    o == null ? null : new OwnedView(o.bookIds(), o.formats()),
                    w == null ? null : new MyWant(w.getId(), w.getStatus().name(), w.getFormats().name(), w.getNote()),
                    a.openRequests().getOrDefault(b.id(), 0));
        }).toList();
    }

    private static Languages languages(LanguageFilter filter, List<BookView> all, List<BookView> shown) {
        return new Languages(filter.language(), filter.international(), all.size() - shown.size(), LanguageFilter.counts(all));
    }

    private static Source source(Cached<?> c) {
        return source("hardcover", c);
    }

    private static Source source(String provider, Cached<?> c) {
        return new Source(provider, c.fetchedAt(), c.stale(), c.problem() == null ? null : c.problem().name());
    }
}
