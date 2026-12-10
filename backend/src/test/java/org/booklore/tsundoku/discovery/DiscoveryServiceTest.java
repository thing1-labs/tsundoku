package org.booklore.tsundoku.discovery;

import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.APIException;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.booklore.tsundoku.discovery.CatalogLinkService.Resolution;
import org.booklore.tsundoku.discovery.DiscoveryDtos.*;
import org.booklore.tsundoku.wants.WantEntity;
import org.booklore.tsundoku.wants.WantService;
import org.booklore.model.dto.BookLoreUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Author, series, book and search pages with owned / wanted markers (hl-67n.24 coverage). */
@ExtendWith(MockitoExtension.class)
class DiscoveryServiceTest {

    private static final Instant FETCHED = Instant.parse("2026-11-18T00:00:00Z");

    @Mock private CatalogService catalog;
    @Mock private CatalogLinkService links;
    @Mock private LocalLibrary localLibrary;
    @Mock private WantService wants;
    @Mock private AuthenticationService authenticationService;
    @Mock private OwnershipIndex index;

    private DiscoveryService service;

    @BeforeEach
    void setUp() {
        service = new DiscoveryService(catalog, links, localLibrary, wants, authenticationService);
    }

    // ---- fixtures ----

    private static Catalog.Book book(String id, Integer year, Integer readers, boolean compilation, Catalog.SeriesRef... series) {
        return new Catalog.Book(id, "Title " + id, null, null, null, year, null, readers, List.of(), List.of(series),
                compilation, true, false, List.of(), null);
    }

    private static Catalog.Book inLanguages(String id, List<String> languages, Catalog.SeriesRef... series) {
        return new Catalog.Book(id, "Title " + id, null, null, null, 2000, null, 100, List.of(), List.of(series),
                false, true, false, List.of(), null, List.of(), List.of(), languages);
    }

    private static Catalog.SeriesRef in(String seriesId, String name, Float position) {
        return new Catalog.SeriesRef(seriesId, name, position);
    }

    private static <T> Cached<T> fresh(T v) {
        return new Cached<>(v, FETCHED, false, null);
    }

    /** Ownership and wishlist state for the books on the page; the rest are neither. */
    private void marks(Map<String, OwnershipIndex.Owned> owned, Map<String, WantEntity> mine, Map<String, Integer> open) {
        when(localLibrary.indexForCurrentUser()).thenReturn(index);
        when(index.match(any())).thenReturn(owned);
        when(wants.annotationsFor(any(), anyList())).thenReturn(new WantService.Annotations(mine, open));
    }

    private void noMarks() {
        marks(Map.of(), Map.of(), Map.of());
    }

    private static OwnershipIndex.Owned owned(long bookId) {
        return new OwnershipIndex.Owned(List.of(bookId), Set.of("EPUB"));
    }

    // ---- search ----

    @Test
    void searchNeedsAtLeastTwoCharacters() {
        assertThatThrownBy(() -> service.search(null)).isInstanceOf(APIException.class);
        assertThatThrownBy(() -> service.search("  a  ")).isInstanceOf(APIException.class);
        verifyNoInteractions(catalog);
    }

    @Test
    void searchMarksOwnedAndWantedBooksAndLinksAuthorsInTheLibrary() {
        Catalog.Author will = new Catalog.Author("hardcover:1", "Will Wight", null, null, 30, List.of(), null);
        Catalog.Book unsouled = book("hardcover:11", 2016, 900, false);
        Catalog.Book soulsmith = book("hardcover:12", 2016, 800, false);
        Catalog.Book other = book("hardcover:13", 2020, 10, false);
        when(catalog.search("cradle")).thenReturn(new Cached<>(new Catalog.SearchResults(List.of(will), List.of(),
                List.of(unsouled, soulsmith, other)), FETCHED, true, Reason.QUOTA_EXHAUSTED));
        when(links.localAuthorsFor(List.of("hardcover:1"))).thenReturn(Map.of("hardcover:1", 7L));
        WantEntity want = WantEntity.builder().id(3L).status(WantEntity.Status.WANTED)
                .formats(WantEntity.Formats.AUDIOBOOK).note("the audiobook").build();
        marks(Map.of("hardcover:11", owned(101)), Map.of("hardcover:12", want), Map.of("hardcover:12", 2));

        SearchPage p = service.search("cradle");

        assertThat(p.authors()).singleElement().satisfies(a -> assertThat(a.localAuthorId()).isEqualTo(7L));
        assertThat(p.books().get(0).owned().bookIds()).containsExactly(101L);
        assertThat(p.books().get(0).want()).isNull();
        assertThat(p.books().get(1).want()).isEqualTo(new MyWant(3L, "WANTED", "AUDIOBOOK", "the audiobook"));
        assertThat(p.books().get(1).openRequests()).isEqualTo(2);
        assertThat(p.books().get(2).owned()).isNull();
        assertThat(p.books().get(2).openRequests()).isZero();
        // a stale answer says so, with the reason, so the page can show "from cache"
        assertThat(p.source()).isEqualTo(new Source("hardcover", FETCHED, true, "QUOTA_EXHAUSTED"));
    }

    // ---- authors ----

    @Test
    void aLibraryAuthorWithoutAHardcoverMatchGetsAnEmptyPageNotAnError() {
        when(links.author(7L)).thenReturn(new Resolution(null, null, false));

        AuthorPage p = service.localAuthor(7L);

        assertThat(p.author()).isNull();
        assertThat(p.localAuthorId()).isEqualTo(7L);
        assertThat(p.link().found()).isFalse();
        verifyNoInteractions(catalog);
    }

    @Test
    void anAuthorPageGroupsSeriesByPopularityStandalonesLastAndCollectionsApart() {
        Catalog.SeriesRef cradle1 = in("hardcover:50", "Cradle", 1f);
        Catalog.SeriesRef cradle2 = in("hardcover:50", "Cradle", 2f);
        Catalog.SeriesRef gate1 = in("hardcover:60", "The Traveler's Gate", 1f);
        List<Catalog.Book> works = List.of(
                book("hardcover:21", 2013, 50, false, gate1),
                book("hardcover:12", 2016, 800, false, cradle2),
                book("hardcover:11", 2016, 900, false, cradle1),
                book("hardcover:30", 2019, 5, false),            // standalone, newer
                book("hardcover:31", 2012, 5, false),            // standalone, older
                book("hardcover:40", 2021, 70, true, cradle1));  // a collection
        Catalog.Author will = new Catalog.Author("hardcover:1", "Will Wight", "Bio", null, 30, List.of(), null);
        when(links.author(7L)).thenReturn(new Resolution("hardcover:1", "Will Wight", true));
        when(catalog.author("hardcover:1")).thenReturn(Optional.of(fresh(new Catalog.AuthorDetail(will, works))));
        marks(Map.of("hardcover:11", owned(101), "hardcover:40", owned(140)), Map.of(), Map.of());

        AuthorPage p = service.localAuthor(7L);

        assertThat(p.localAuthorId()).isEqualTo(7L);
        assertThat(p.link().chosenByUser()).isTrue();
        assertThat(p.groups()).extracting(g -> g.series() == null ? null : g.series().name())
                .containsExactly("Cradle", "The Traveler's Gate", null);
        assertThat(p.groups().get(0).books()).extracting(v -> v.book().id()).containsExactly("hardcover:11", "hardcover:12");
        assertThat(p.groups().get(2).books()).extracting(v -> v.book().id()).containsExactly("hardcover:31", "hardcover:30");
        assertThat(p.collections()).extracting(v -> v.book().id()).containsExactly("hardcover:40");
        // the owned collection does not count towards "you own 1 of 5"
        assertThat(p.ownedCount()).isEqualTo(1);
        assertThat(p.bookCount()).isEqualTo(5);
        verify(links, never()).localAuthorsFor(any());
    }

    @Test
    void announcedBooksAreListedButNotCounted() {
        // Hardcover lists a series' planned books with a future year (hl-67n.111)
        Catalog.SeriesRef sa1 = in("hardcover:997", "The Stormlight Archive", 1f);
        Catalog.SeriesRef sa6 = in("hardcover:997", "The Stormlight Archive", 6f);
        Catalog.SeriesRef sa7 = in("hardcover:997", "The Stormlight Archive", 7f);
        List<Catalog.Book> works = List.of(
                book("hardcover:1", 2010, 900, false, sa1),
                book("hardcover:6", 2998, 300, false, sa6),
                book("hardcover:7", 2999, 200, false, sa7));
        Catalog.Author brandon = new Catalog.Author("hardcover:2", "Brandon Sanderson", null, null, 300, List.of(), null);
        when(catalog.author("hardcover:2")).thenReturn(Optional.of(fresh(new Catalog.AuthorDetail(brandon, works))));
        when(links.localAuthorsFor(List.of("hardcover:2"))).thenReturn(Map.of());
        marks(Map.of("hardcover:1", owned(101)), Map.of(), Map.of());

        AuthorPage p = service.catalogAuthor("hardcover:2");

        assertThat(p.groups().getFirst().books()).extracting(v -> v.book().id())
                .containsExactly("hardcover:1", "hardcover:6", "hardcover:7");
        assertThat(p.ownedCount()).isEqualTo(1);
        assertThat(p.bookCount()).isEqualTo(1);
    }

    @Test
    void aCatalogueAuthorPageFindsItsLibraryAuthorThroughTheLinks() {
        Catalog.Author will = new Catalog.Author("hardcover:1", "Will Wight", null, null, 30, List.of(), null);
        when(catalog.author("hardcover:1")).thenReturn(Optional.of(fresh(new Catalog.AuthorDetail(will, List.of()))));
        when(links.localAuthorsFor(List.of("hardcover:1"))).thenReturn(Map.of("hardcover:1", 7L));
        noMarks();

        AuthorPage p = service.catalogAuthor("hardcover:1");

        assertThat(p.localAuthorId()).isEqualTo(7L);
        assertThat(p.link()).isNull();
        assertThat(p.groups()).isEmpty();
    }

    @Test
    void anAuthorHardcoverDoesNotKnowIsNotFound() {
        when(catalog.author("hardcover:404")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.catalogAuthor("hardcover:404")).isInstanceOf(APIException.class)
                .hasMessageContaining("Author not found");
    }

    // ---- series ----

    @Test
    void ownedOfNumberedCountsOnlyWholeNumberedEntries() {
        Catalog.Series cradle = new Catalog.Series("hardcover:50", "Cradle", "Will Wight", 14, 12, null);
        List<Catalog.SeriesEntry> entries = List.of(
                new Catalog.SeriesEntry(1f, book("hardcover:11", 2016, 900, false)),
                new Catalog.SeriesEntry(1.5f, book("hardcover:15", 2017, 100, false)),  // a novella
                new Catalog.SeriesEntry(2f, book("hardcover:12", 2016, 800, false)),
                new Catalog.SeriesEntry(null, book("hardcover:99", 2022, 50, false)));  // an extra
        when(links.series(eq("Cradle"), any())).thenReturn(new Resolution("hardcover:50", "Cradle", false));
        when(catalog.series("hardcover:50")).thenReturn(Optional.of(fresh(new Catalog.SeriesDetail(cradle, entries))));
        marks(Map.of("hardcover:11", owned(101), "hardcover:15", owned(115), "hardcover:99", owned(199)), Map.of(), Map.of());

        SeriesPage p = service.localSeries("Cradle");

        assertThat(p.entries()).hasSize(4);
        assertThat(p.ownedNumbered()).isEqualTo(1);
        assertThat(p.numbered()).isEqualTo(2);
        assertThat(p.link().found()).isTrue();
    }

    @Test
    void announcedBooksDoNotLengthenASeries() {
        Catalog.Series sa = new Catalog.Series("hardcover:997", "The Stormlight Archive", "Brandon Sanderson", 10, 10, null);
        List<Catalog.SeriesEntry> entries = List.of(
                new Catalog.SeriesEntry(1f, book("hardcover:1", 2010, 900, false)),
                new Catalog.SeriesEntry(2f, book("hardcover:2", 2014, 800, false)),
                new Catalog.SeriesEntry(6f, book("hardcover:6", 2999, 300, false)));
        when(links.series(eq("The Stormlight Archive"), any())).thenReturn(new Resolution("hardcover:997", "The Stormlight Archive", false));
        when(catalog.series("hardcover:997")).thenReturn(Optional.of(fresh(new Catalog.SeriesDetail(sa, entries))));
        marks(Map.of("hardcover:1", owned(101)), Map.of(), Map.of());

        SeriesPage p = service.localSeries("The Stormlight Archive");

        assertThat(p.entries()).hasSize(3);
        assertThat(p.ownedNumbered()).isEqualTo(1);
        assertThat(p.numbered()).isEqualTo(2);
    }

    @Test
    void aLibrarySeriesIsLookedUpWithinTheCallersOwnLibraries() {
        BookLoreUser.UserPermissions p = new BookLoreUser.UserPermissions();
        p.setAdmin(false);
        when(authenticationService.getAuthenticatedUser()).thenReturn(BookLoreUser.builder().id(2L).permissions(p)
                .assignedLibraries(List.of(org.booklore.model.dto.Library.builder().id(4L).build())).build());
        when(links.series(eq("Cradle"), any())).thenReturn(new Resolution(null, null, false));

        service.localSeries("Cradle");

        verify(links).series("Cradle", Optional.of(java.util.Set.of(4L)));
    }

    @Test
    void aLibrarySeriesWithoutAHardcoverMatchGetsAnEmptyPage() {
        when(links.series(eq("Cradle"), any())).thenReturn(new Resolution(null, null, false));
        SeriesPage p = service.localSeries("Cradle");
        assertThat(p.series()).isNull();
        assertThat(p.entries()).isEmpty();
        verifyNoInteractions(catalog);
    }

    @Test
    void aSeriesHardcoverDoesNotKnowIsNotFound() {
        when(catalog.series("hardcover:404")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.catalogSeries("hardcover:404")).isInstanceOf(APIException.class);
    }

    // ---- books, status ----

    @Test
    void aBookPageCarriesItsEditionsAndMarks() {
        Catalog.Book b = book("hardcover:11", 2016, 900, false);
        when(catalog.book("hardcover:11")).thenReturn(Optional.of(fresh(new Catalog.BookDetail(b, List.of()))));
        marks(Map.of("hardcover:11", owned(101)), Map.of(), Map.of());

        BookPage p = service.book("hardcover:11");

        assertThat(p.book().owned().formats()).containsExactly("EPUB");
        assertThat(p.source().stale()).isFalse();
        assertThat(p.source().problem()).isNull();
    }

    @Test
    void aBookHardcoverDoesNotKnowIsNotFound() {
        when(catalog.book("hardcover:404")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.book("hardcover:404")).isInstanceOf(APIException.class);
    }

    @Test
    void statusPassesTheQuotaThrough() {
        when(catalog.status()).thenReturn(new CatalogService.Status("hardcover", true, 40L, FETCHED));
        assertThat(service.status()).isEqualTo(new Status("hardcover", true, 40L, FETCHED));
    }

    // ---- pure helpers ----

    @Test
    void theNumberedSeriesIsPrimaryOverAnUnnumberedOne() {
        Catalog.Book b = book("hardcover:1", null, null, false,
                in("hardcover:70", "Cradle Universe", null), in("hardcover:50", "Cradle", 3f));
        assertThat(DiscoveryService.primarySeries(b)).get().extracting(Catalog.SeriesRef::id).isEqualTo("hardcover:50");
        assertThat(DiscoveryService.primarySeries(book("hardcover:2", null, null, false))).isEmpty();
    }

    @Test
    void withinASeriesUnnumberedBooksComeLastThenByYear() {
        Catalog.SeriesRef unnumbered = in("hardcover:50", "Cradle", null);
        List<BookView> views = List.of(
                new BookView(book("hardcover:3", 2020, 1, false, unnumbered), null, null, 0),
                new BookView(book("hardcover:2", 2018, 1, false, in("hardcover:50", "Cradle", 2f)), null, null, 0),
                new BookView(book("hardcover:4", 2019, 1, false, unnumbered), null, null, 0));
        assertThat(DiscoveryService.group(views)).singleElement()
                .satisfies(g -> assertThat(g.books()).extracting(v -> v.book().id())
                        .containsExactly("hardcover:2", "hardcover:4", "hardcover:3"));
    }

    // ---- languages (hl-67n.25) ----

    private AuthorPage simmons(List<Catalog.Book> works, Map<String, OwnershipIndex.Owned> owned,
                               String language, Boolean international) {
        Catalog.Author dan = new Catalog.Author("hardcover:166124", "Dan Simmons", null, null, 99, List.of(), null);
        when(catalog.author("hardcover:166124")).thenReturn(Optional.of(fresh(new Catalog.AuthorDetail(dan, works))));
        when(links.localAuthorsFor(any())).thenReturn(Map.of());
        marks(owned, Map.of(), Map.of());
        return service.catalogAuthor("hardcover:166124", language, international);
    }

    private static List<String> ids(AuthorPage p) {
        return p.groups().stream().flatMap(g -> g.books().stream()).map(v -> v.book().id()).toList();
    }

    private static final List<Catalog.Book> SIMMONS = List.of(
            inLanguages("hardcover:1", List.of("en", "fr", "de")),   // Hyperion
            inLanguages("hardcover:2", List.of("fr")),               // La Chute d'Hypérion
            inLanguages("hardcover:3", List.of("fr", "cs")),         // L'Éveil d'Endymion, owned in French
            inLanguages("hardcover:4", List.of()));                  // nobody recorded a language

    @Test
    void anAuthorPageShowsBooksInTheReadersLanguageUnknownOnesAndOwnedOnes() {
        AuthorPage p = simmons(SIMMONS, Map.of("hardcover:3", owned(103)), null, null);

        assertThat(ids(p)).containsExactlyInAnyOrder("hardcover:1", "hardcover:3", "hardcover:4");
        assertThat(p.languages().language()).isEqualTo("en");
        assertThat(p.languages().international()).isFalse();
        assertThat(p.languages().hidden()).isEqualTo(1);
        assertThat(p.languages().available()).containsExactly(
                Map.entry("fr", 3), Map.entry("cs", 1), Map.entry("de", 1), Map.entry("en", 1));
        assertThat(p.bookCount()).isEqualTo(3);
    }

    @Test
    void theRequestCanAskForAnotherLanguageOrForEveryLanguage() {
        assertThat(ids(simmons(SIMMONS, Map.of(), "fr-FR", null)))
                .containsExactlyInAnyOrder("hardcover:1", "hardcover:2", "hardcover:3", "hardcover:4");
        assertThat(ids(simmons(SIMMONS, Map.of(), "de", null))).containsExactlyInAnyOrder("hardcover:1", "hardcover:4");
        AuthorPage all = simmons(SIMMONS, Map.of(), null, true);
        assertThat(ids(all)).hasSize(4);
        assertThat(all.languages().hidden()).isZero();
        assertThat(all.languages().international()).isTrue();
    }

    @Test
    void withoutARequestChoiceTheUsersSavedLanguageApplies() {
        BookLoreUser user = new BookLoreUser();
        BookLoreUser.UserSettings settings = new BookLoreUser.UserSettings();
        settings.setTsundokuLanguage("cs");
        user.setUserSettings(settings);
        when(authenticationService.getAuthenticatedUser()).thenReturn(user);

        AuthorPage p = simmons(SIMMONS, Map.of(), null, null);

        assertThat(p.languages().language()).isEqualTo("cs");
        assertThat(ids(p)).containsExactlyInAnyOrder("hardcover:3", "hardcover:4");
    }

    @Test
    void aSeriesPageLeavesOutTranslationsAndSaysHowManyItHid() {
        Catalog.Series hyperion = new Catalog.Series("hardcover:70", "Hyperion Cantos", "Dan Simmons", 4, 4, null);
        List<Catalog.SeriesEntry> entries = List.of(
                new Catalog.SeriesEntry(1f, inLanguages("hardcover:1", List.of("en", "fr"))),
                new Catalog.SeriesEntry(1f, inLanguages("hardcover:5", List.of("it"))),
                new Catalog.SeriesEntry(2f, inLanguages("hardcover:2", List.of("fr"))));
        when(catalog.series("hardcover:70")).thenReturn(Optional.of(fresh(new Catalog.SeriesDetail(hyperion, entries))));
        noMarks();

        SeriesPage p = service.catalogSeries("hardcover:70", null, null);

        assertThat(p.entries()).extracting(e -> e.book().book().id()).containsExactly("hardcover:1");
        assertThat(p.numbered()).isEqualTo(1);
        assertThat(p.languages().hidden()).isEqualTo(2);
    }
}
