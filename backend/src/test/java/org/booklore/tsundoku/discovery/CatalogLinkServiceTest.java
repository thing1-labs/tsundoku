package org.booklore.tsundoku.discovery;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.booklore.exception.APIException;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.repository.AuthorRepository;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.discovery.CatalogLinkEntity.Kind;
import org.booklore.tsundoku.discovery.CatalogLinkService.Resolution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.AdditionalMatchers.and;
import static org.mockito.Mockito.*;

/**
 * Which Hardcover author or series a library one is: a hand-picked link, then the Hardcover ids on
 * our books, then a name search; "nothing found" is remembered for three days (hl-67n.24 coverage).
 * The two JPQL queries are mocked here; their SQL runs against MariaDB in TsundokuMariaDbTest.
 */
@ExtendWith(MockitoExtension.class)
class CatalogLinkServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-18T00:00:00Z");

    @Mock private CatalogLinkRepository links;
    @Mock private AuthorRepository authors;
    @Mock private CatalogService catalog;
    @Mock private EntityManager em;
    /** An admin: every library. */
    private static final Optional<Set<Long>> ALL = Optional.empty();

    @Mock private TypedQuery<Object[]> booksQuery;
    @Mock private TypedQuery<String> authorNamesQuery;

    private CatalogLinkService service;

    @BeforeEach
    void setUp() {
        service = new CatalogLinkService(links, authors, catalog);
        ReflectionTestUtils.setField(service, "em", em);
    }

    // ---- fixtures ----

    private void libraryAuthor(long id, String name) {
        AuthorEntity a = new AuthorEntity();
        a.setId(id);
        a.setName(name);
        when(authors.findById(id)).thenReturn(Optional.of(a));
    }

    /** Rows of (title, hardcoverBookId) for the author's or series' books. */
    private void ourBooks(Object[]... rows) {
        when(em.createQuery(contains("m.title, m.hardcoverBookId"), eq(Object[].class))).thenReturn(booksQuery);
        when(booksQuery.setParameter(anyString(), any())).thenReturn(booksQuery);
        when(booksQuery.getResultList()).thenReturn(List.of(rows));
    }

    private void seriesAuthors(String... names) {
        when(em.createQuery(contains("DISTINCT a.name"), eq(String.class))).thenReturn(authorNamesQuery);
        when(authorNamesQuery.setParameter(anyString(), any())).thenReturn(authorNamesQuery);
        when(authorNamesQuery.getResultList()).thenReturn(List.of(names));
    }

    private void remembered(Kind kind, String key, String catalogId, Instant linkedAt) {
        when(links.findById(new CatalogLinkEntity.Key(kind, key))).thenReturn(Optional.of(CatalogLinkEntity.builder()
                .kind(kind).localKey(key).catalogId(catalogId).catalogName(catalogId == null ? null : "Linked")
                .chosenByUser(false).linkedAt(linkedAt).build()));
    }

    private static Catalog.Author hcAuthor(String id, String name, int books, String... knownFor) {
        return new Catalog.Author(id, name, null, null, books, List.of(knownFor), null);
    }

    private static Catalog.Series hcSeries(String id, String name, String author, int books) {
        return new Catalog.Series(id, name, author, books, books, null);
    }

    private static Catalog.Book hcBook(String id, List<Catalog.AuthorRef> authors, List<Catalog.SeriesRef> series) {
        return new Catalog.Book(id, "t", null, null, null, null, null, null, authors, series, false, null, null, List.of(), null);
    }

    private static <T> Cached<T> cached(T v) {
        return new Cached<>(v, NOW, false, null);
    }

    private CatalogLinkEntity savedLink() {
        ArgumentCaptor<CatalogLinkEntity> c = ArgumentCaptor.forClass(CatalogLinkEntity.class);
        verify(links).save(c.capture());
        return c.getValue();
    }

    // ---- authors ----

    @Test
    void aRememberedLinkIsUsedWithoutAskingHardcover() {
        libraryAuthor(7, "Will Wight");
        remembered(Kind.AUTHOR, "7", "hardcover:1", NOW.minus(Duration.ofDays(400)));

        assertThat(service.author(7).catalogId()).isEqualTo("hardcover:1");
        verifyNoInteractions(catalog, em);
        verify(links, never()).save(any());
    }

    @Test
    void nothingFoundIsRememberedForAWeek() {
        libraryAuthor(7, "Will Wight");
        remembered(Kind.AUTHOR, "7", null, Instant.now().minus(Duration.ofDays(2)));

        assertThat(service.author(7).found()).isFalse();
        verifyNoInteractions(catalog);
    }

    @Test
    void afterAWeekANotFoundAuthorIsLookedUpAgain() {
        libraryAuthor(7, "Will Wight");
        remembered(Kind.AUTHOR, "7", null, Instant.now().minus(Duration.ofDays(8)));
        ourBooks(new Object[]{"Unsouled", null});
        when(catalog.searchAuthors("Will Wight")).thenReturn(cached(new CatalogService.AuthorHits(
                List.of(hcAuthor("hardcover:1", "Will Wight", 30, "Unsouled")))));

        assertThat(service.author(7).catalogId()).isEqualTo("hardcover:1");
    }

    @Test
    void theHardcoverIdsOnOurBooksDecideBeforeAnyNameSearch() {
        libraryAuthor(7, "Wight, Will");
        remembered(Kind.AUTHOR, "7", null, Instant.now().minus(Duration.ofDays(30)));
        // Junk and blank ids are ignored; the same id twice is asked once.
        ourBooks(new Object[]{"Unsouled", "11"}, new Object[]{"Soulsmith", " 12 "}, new Object[]{"Blackflame", "11"},
                new Object[]{"Skysworn", "abc"}, new Object[]{"Ghostwater", null});
        Catalog.AuthorRef will = new Catalog.AuthorRef("hardcover:1", "Will Wight");
        Catalog.AuthorRef coAuthor = new Catalog.AuthorRef("hardcover:2", "Someone Else");
        when(catalog.booksByHardcoverIds(List.of(11L, 12L))).thenReturn(List.of(
                hcBook("hardcover:11", List.of(will, coAuthor), List.of()),
                hcBook("hardcover:12", List.of(will), List.of())));

        Resolution r = service.author(7);

        assertThat(r.catalogId()).isEqualTo("hardcover:1");
        assertThat(r.chosenByUser()).isFalse();
        verify(catalog, never()).searchAuthors(anyString());
        assertThat(savedLink().getLocalKey()).isEqualTo("7");
    }

    @Test
    void atMostTenOfOurHardcoverIdsAreLookedUp() {
        libraryAuthor(7, "Will Wight");
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(IntStream.rangeClosed(1, 15).mapToObj(i -> new Object[]{"Book " + i, String.valueOf(i)}).toArray(Object[][]::new));
        when(catalog.booksByHardcoverIds(anyList())).thenReturn(List.of());
        when(catalog.searchAuthors("Will Wight")).thenReturn(cached(new CatalogService.AuthorHits(List.of())));

        service.author(7);

        verify(catalog).booksByHardcoverIds(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L));
    }

    @Test
    void withoutIdsTheNameSearchPicksTheAuthorWhoWroteOurTitles() {
        libraryAuthor(7, "Will Wight");
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Unsouled (Cradle Book 1)", null});
        when(catalog.searchAuthors("Will Wight")).thenReturn(cached(new CatalogService.AuthorHits(List.of(
                hcAuthor("hardcover:9", "Will Wight", 90, "Something Else"),
                hcAuthor("hardcover:1", "Will Wight", 30, "Unsouled")))));

        assertThat(service.author(7).catalogId()).isEqualTo("hardcover:1");
    }

    @Test
    void aFailedNameSearchIsSavedAsNotFound() {
        libraryAuthor(7, "Will Wight");
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks();
        when(catalog.searchAuthors("Will Wight")).thenReturn(cached(new CatalogService.AuthorHits(List.of(
                hcAuthor("hardcover:5", "Someone Else", 3)))));

        assertThat(service.author(7).found()).isFalse();
        CatalogLinkEntity saved = savedLink();
        assertThat(saved.getCatalogId()).isNull();
        assertThat(saved.getLinkedAt()).isNotNull();
    }

    @Test
    void anUnknownLibraryAuthorIsNotFound() {
        when(authors.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.author(99)).isInstanceOf(APIException.class).hasMessageContaining("99");
        assertThatThrownBy(() -> service.authorCandidates(99)).isInstanceOf(APIException.class);
    }

    @Test
    void candidatesAreTheNameSearch() {
        libraryAuthor(7, "Will Wight");
        when(catalog.searchAuthors("Will Wight")).thenReturn(cached(new CatalogService.AuthorHits(List.of(
                hcAuthor("hardcover:1", "Will Wight", 30)))));
        assertThat(service.authorCandidates(7)).extracting(Catalog.Author::id).containsExactly("hardcover:1");
    }

    @Test
    void aHandPickedAuthorIsSavedAsChosenAndALongNameIsCut() {
        libraryAuthor(7, "Will Wight");
        Resolution r = service.chooseAuthor(7, "hardcover:1", "W".repeat(300));

        assertThat(r.chosenByUser()).isTrue();
        CatalogLinkEntity saved = savedLink();
        assertThat(saved.isChosenByUser()).isTrue();
        assertThat(saved.getCatalogName()).hasSize(255);
    }

    @Test
    void aHandPickedIdMustBeAHardcoverId() {
        libraryAuthor(7, "Will Wight");
        assertThatThrownBy(() -> service.chooseAuthor(7, "B00ASIN", "x")).isInstanceOf(APIException.class);
        verify(links, never()).save(any());
    }

    @Test
    void localAuthorsForKeepsTheFirstLinkPerCatalogueAuthor() {
        assertThat(service.localAuthorsFor(List.of())).isEmpty();
        verifyNoInteractions(links);

        when(links.findByKindAndCatalogIdIn(Kind.AUTHOR, List.of("hardcover:1"))).thenReturn(List.of(
                CatalogLinkEntity.builder().kind(Kind.AUTHOR).localKey("7").catalogId("hardcover:1").build(),
                CatalogLinkEntity.builder().kind(Kind.AUTHOR).localKey("8").catalogId("hardcover:1").build()));
        assertThat(service.localAuthorsFor(List.of("hardcover:1"))).containsEntry("hardcover:1", 7L).hasSize(1);
    }

    // ---- series ----

    @Test
    void aBlankSeriesNameIsNeverLookedUp() {
        assertThat(service.series("  ", ALL).found()).isFalse();
        verifyNoInteractions(links, catalog, em);
    }

    @Test
    void aRememberedSeriesIsKeyedByItsNormalisedName() {
        remembered(Kind.SERIES, "cradle", "hardcover:50", NOW);
        ourBooks(new Object[]{"Unsouled", null});
        assertThat(service.series("  CRADLE ", ALL).catalogId()).isEqualTo("hardcover:50");
        verifyNoInteractions(catalog);
    }

    @Test
    void seriesFromTheHardcoverIdsOnOurBooks() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Unsouled", "11"});
        when(catalog.booksByHardcoverIds(List.of(11L))).thenReturn(List.of(hcBook("hardcover:11", List.of(),
                List.of(new Catalog.SeriesRef("hardcover:50", "Cradle", 1f), new Catalog.SeriesRef("hardcover:77", "Other", 3f)))));

        assertThat(service.series("Cradle", ALL).catalogId()).isEqualTo("hardcover:50");
        verify(catalog, never()).searchSeries(anyString());
    }

    @Test
    void whenTheBareNameFindsOtherCradlesTheSearchIsRepeatedWithOurAuthor() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Unsouled", null});
        seriesAuthors("Will Wight");
        when(catalog.searchSeries("Cradle")).thenReturn(cached(new CatalogService.SeriesHits(List.of(
                hcSeries("hardcover:60", "Cradle", "Someone Else", 4)))));
        when(catalog.searchSeries("Cradle Will Wight")).thenReturn(cached(new CatalogService.SeriesHits(List.of(
                hcSeries("hardcover:60", "Cradle", "Someone Else", 4),
                hcSeries("hardcover:50", "Cradle", "Will Wight", 12)))));

        assertThat(service.series("Cradle", ALL).catalogId()).isEqualTo("hardcover:50");
        assertThat(savedLink().getLocalKey()).isEqualTo("cradle");
    }

    @Test
    void theRetryWithOurAuthorLeavesOutALeadingArticle() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"The Atrocity Archives", null});
        seriesAuthors("Charles Stross");
        when(catalog.searchSeries("The Laundry Files")).thenReturn(cached(new CatalogService.SeriesHits(List.of(
                hcSeries("hardcover:190714", "The Laundry Files #5", "Charles Stross", 0)))));
        when(catalog.searchSeries("Laundry Files Charles Stross")).thenReturn(cached(new CatalogService.SeriesHits(List.of(
                hcSeries("hardcover:1859", "Laundry Files", "Charles Stross", 21)))));

        assertThat(service.series("The Laundry Files", ALL).catalogId()).isEqualTo("hardcover:1859");
    }

    @Test
    void aNarratorCreditedFirstDoesNotHideTheSeries() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"He Who Fights with Monsters 2", null});
        seriesAuthors("Heath Miller", "Shirtaloon");
        var none = cached(new CatalogService.SeriesHits(List.of()));
        when(catalog.searchSeries("He Who Fights with Monsters")).thenReturn(none);
        when(catalog.searchSeries("He Who Fights with Monsters Heath Miller")).thenReturn(none);
        when(catalog.searchSeries("He Who Fights with Monsters Shirtaloon")).thenReturn(cached(new CatalogService.SeriesHits(List.of(
                hcSeries("hardcover:70", "He Who Fights with Monsters", "Shirtaloon", 13)))));

        assertThat(service.series("He Who Fights with Monsters", ALL).catalogId()).isEqualTo("hardcover:70");
    }

    @Test
    void anExactNameFromALaterSearchBeatsALooseOneFromTheFirst() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Dawn", null});
        seriesAuthors("Octavia E. Butler");
        when(catalog.searchSeries("Xenogenesis Trilogy")).thenReturn(cached(new CatalogService.SeriesHits(List.of(
                hcSeries("hardcover:1", "Xenogenesis", "Octavia E. Butler", 3)))));
        when(catalog.searchSeries("Xenogenesis Trilogy Octavia E. Butler")).thenReturn(cached(new CatalogService.SeriesHits(List.of(
                hcSeries("hardcover:2", "Xenogenesis Trilogy", "Octavia E. Butler", 3)))));

        assertThat(service.series("Xenogenesis Trilogy", ALL).catalogId()).isEqualTo("hardcover:2");
    }

    @Test
    void candidatesAreOfferedOnlyForASeriesTheCallerCanSee() {
        ourBooks();
        assertThatThrownBy(() -> service.seriesCandidates("Cradle", Optional.of(Set.of(2L)))).isInstanceOf(APIException.class);
        verifyNoInteractions(catalog);
    }

    @Test
    void aSeriesWithNoKnownAuthorIsNotSearchedTwice() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Unsouled", null});
        seriesAuthors();
        when(catalog.searchSeries("Cradle")).thenReturn(cached(new CatalogService.SeriesHits(new ArrayList<>())));

        assertThat(service.series("Cradle", ALL).found()).isFalse();
        verify(catalog, times(1)).searchSeries(anyString());
    }

    // ---- who may ask about a library series (hl-67n.24 item 9) ----

    @Test
    void aSeriesWithNoBookTheCallerCanSeeIsNotFoundEvenIfALinkIsRemembered() {
        ourBooks();
        assertThatThrownBy(() -> service.series("Cradle", Optional.of(Set.of(2L)))).isInstanceOf(APIException.class);
        verifyNoInteractions(links, catalog);
    }

    @Test
    void aUserWithNoLibrariesIsAnsweredWithoutAQuery() {
        assertThatThrownBy(() -> service.series("Cradle", Optional.of(Set.of()))).isInstanceOf(APIException.class);
        verifyNoInteractions(em, links, catalog);
    }

    @Test
    void theLookupIsLimitedToTheCallersLibrariesAndLiveBooks() {
        remembered(Kind.SERIES, "cradle", "hardcover:50", NOW);
        ourBooks(new Object[]{"Unsouled", null});

        service.series("Cradle", Optional.of(Set.of(2L, 3L)));

        verify(em).createQuery(and(contains("b.library.id IN :libs"), contains("b.deleted")), eq(Object[].class));
        verify(booksQuery).setParameter("libs", Set.of(2L, 3L));
    }

    @Test
    void anAdminsLookupIsNotLimitedToLibraries() {
        remembered(Kind.SERIES, "cradle", "hardcover:50", NOW);
        ourBooks(new Object[]{"Unsouled", null});
        service.series("Cradle", ALL);
        verify(booksQuery, never()).setParameter(eq("libs"), any());
    }

    @Test
    void choosingASeriesNeedsANameAndAHardcoverId() {
        assertThatThrownBy(() -> service.chooseSeries(" ", "hardcover:50", "Cradle")).isInstanceOf(APIException.class);
        assertThatThrownBy(() -> service.chooseSeries("Cradle", "nope", "Cradle")).isInstanceOf(APIException.class);
        verify(links, never()).save(any());

        assertThat(service.chooseSeries("Cradle", "hardcover:50", "Cradle").chosenByUser()).isTrue();
        assertThat(savedLink().getLocalKey()).isEqualTo("cradle");
    }

    // ---- ComicVine, for comics Hardcover doesn't list (hl-67n.60) ----

    private static Catalog.Series cvVolume(String id, String name, int issues) {
        return new Catalog.Series(id, name, "BOOM! Studios, 2012", issues, issues, null);
    }

    @Test
    void whenHardcoverHasNothingTheOneFittingComicVineVolumeIsLinked() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Adventure Time #18", null, 18f}, new Object[]{"Adventure Time #42", null, 42f});
        seriesAuthors();
        when(catalog.searchSeries(anyString())).thenReturn(cached(new CatalogService.SeriesHits(List.of())));
        when(catalog.comicsConfigured()).thenReturn(true);
        when(catalog.searchComicSeries("Adventure Time")).thenReturn(List.of(
                cvVolume("comicvine:4050-1", "Adventure Time", 75), cvVolume("comicvine:4050-2", "Adventure Time", 5)));

        assertThat(service.series("Adventure Time", Optional.empty()).catalogId()).isEqualTo("comicvine:4050-1");
        assertThat(savedLink().getCatalogId()).isEqualTo("comicvine:4050-1");
    }

    @Test
    void aComicVineFailureIsNotRememberedAsNoMatch() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Lobster Johnson", null, 1f});
        seriesAuthors();
        when(catalog.searchSeries(anyString())).thenReturn(cached(new CatalogService.SeriesHits(List.of())));
        when(catalog.comicsConfigured()).thenReturn(true);
        when(catalog.searchComicSeries(anyString())).thenThrow(new CatalogUnavailableException(
                CatalogUnavailableException.Reason.RATE_LIMITED, "slow down"));

        assertThat(service.series("Lobster Johnson", Optional.empty()).found()).isFalse();
        verify(links, never()).save(any());
    }

    @Test
    void withoutAComicVineKeyComicVineIsNeverAsked() {
        when(links.findById(any())).thenReturn(Optional.empty());
        ourBooks(new Object[]{"Lobster Johnson", null, 1f});
        seriesAuthors();
        when(catalog.searchSeries(anyString())).thenReturn(cached(new CatalogService.SeriesHits(List.of())));

        service.series("Lobster Johnson", Optional.empty());
        verify(catalog, never()).searchComicSeries(anyString());
    }

    @Test
    void aComicVineVolumeMayBeChosenByHand() {
        assertThat(service.chooseSeries("Lobster Johnson", "comicvine:4050-77", "Lobster Johnson").catalogId())
                .isEqualTo("comicvine:4050-77");
        assertThatThrownBy(() -> service.chooseSeries("Lobster Johnson", "comicvine:4000-77", "an issue"))
                .isInstanceOf(APIException.class);
    }
}
