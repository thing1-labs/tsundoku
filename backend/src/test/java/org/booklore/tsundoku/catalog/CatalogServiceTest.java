package org.booklore.tsundoku.catalog;

import org.booklore.tsundoku.catalog.Catalog.*;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The cache keys, lifetimes and request sizes behind every catalogue lookup (hl-67n.24 coverage). */
@ExtendWith(MockitoExtension.class)
class CatalogServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-18T00:00:00Z");

    @Mock private HardcoverCatalogClient hardcover;
    @Mock private CatalogCache cache;

    private CatalogService service;

    @BeforeEach
    void setUp() {
        service = new CatalogService(hardcover, mock(ComicVineCatalogClient.class), cache);
    }

    /** The cache answers by running the loader, as on a miss. */
    @SuppressWarnings("unchecked")
    private void cacheMisses() {
        when(cache.get(anyString(), any(Duration.class), any(), any())).thenAnswer(inv -> {
            Optional<Object> loaded = ((Supplier<Optional<Object>>) inv.getArgument(3)).get();
            return loaded.map(v -> new Cached<>(v, NOW, false, null));
        });
    }

    private static Author author(String id) {
        return new Author(id, "Author " + id, null, null, 1, List.of(), null);
    }

    private static Book book(String id) {
        return new Book(id, "Book " + id, null, null, null, 2020, null, null, List.of(), List.of(), false,
                true, false, List.of(), null);
    }

    @Test
    void queriesAreTrimmedCollapsedLowercasedAndCappedSoTheCacheKeyIsStable() {
        assertThat(CatalogService.normalizeQuery(null)).isEmpty();
        assertThat(CatalogService.normalizeQuery("  Will \t  WIGHT \n")).isEqualTo("will wight");
        assertThat(CatalogService.normalizeQuery("x".repeat(500))).hasSize(120);
    }

    @Test
    void searchAsksForAFewOfEachKindUnderOneDailyCacheEntry() {
        cacheMisses();
        when(hardcover.searchAuthors("cradle", 6)).thenReturn(List.of(author("hardcover:1")));
        when(hardcover.searchSeries("cradle", 6)).thenReturn(List.of());
        when(hardcover.searchBooks("cradle", 15)).thenReturn(List.of(book("hardcover:9")));

        Cached<SearchResults> r = service.search("  Cradle ");

        assertThat(r.value().authors()).hasSize(1);
        assertThat(r.value().books()).hasSize(1);
        verify(cache).get(eq("hc:search:cradle"), eq(CatalogService.SEARCH_TTL), eq(SearchResults.class), any());
    }

    @Test
    void authorAndSeriesSearchesHaveTheirOwnKeysAndAWeekOfLife() {
        cacheMisses();
        when(hardcover.searchAuthors("will wight", 10)).thenReturn(List.of(author("hardcover:1")));
        when(hardcover.searchSeries("cradle", 10)).thenReturn(List.of());

        assertThat(service.searchAuthors("Will Wight").value().authors()).hasSize(1);
        assertThat(service.searchSeries("Cradle").value().series()).isEmpty();

        verify(cache).get(eq("hc:authors:will wight"), eq(CatalogService.AUTHOR_TTL), eq(CatalogService.AuthorHits.class), any());
        verify(cache).get(eq("hc:series-search:cradle"), eq(CatalogService.SERIES_TTL), eq(CatalogService.SeriesHits.class), any());
    }

    @Test
    void anIdThatIsNotHardcoversNeverReachesTheCacheOrTheNetwork() {
        assertThat(service.author("B00ASIN")).isEmpty();
        assertThat(service.authorProfile("hardcover:abc")).isEmpty();
        assertThat(service.series("hardcover:0")).isEmpty();
        assertThat(service.book(null)).isEmpty();
        verifyNoInteractions(cache, hardcover);
    }

    @Test
    void authorDetailAndProfileAreCachedSeparatelyByNumericId() {
        cacheMisses();
        when(hardcover.author(5L)).thenReturn(Optional.of(new AuthorDetail(author("hardcover:5"), List.of())));
        when(hardcover.authors(List.of(5L))).thenReturn(List.of(author("hardcover:5")));

        assertThat(service.author("hardcover:5")).isPresent();
        assertThat(service.authorProfile("hardcover:5")).get().extracting(c -> c.value().id()).isEqualTo("hardcover:5");

        verify(cache).get(eq("hc:author:v2:5"), eq(CatalogService.AUTHOR_TTL), eq(AuthorDetail.class), any());
        verify(cache).get(eq("hc:author-profile:5"), eq(CatalogService.AUTHOR_TTL), eq(Author.class), any());
    }

    @Test
    void anUnknownAuthorProfileIsEmpty() {
        cacheMisses();
        when(hardcover.authors(List.of(404L))).thenReturn(List.of());
        assertThat(service.authorProfile("hardcover:404")).isEmpty();
    }

    @Test
    void seriesIsCachedForAWeek() {
        cacheMisses();
        when(hardcover.series(7L)).thenReturn(Optional.empty());
        assertThat(service.series("hardcover:7")).isEmpty();
        verify(cache).get(eq("hc:series:7"), eq(CatalogService.SERIES_TTL), eq(SeriesDetail.class), any());
    }

    @Test
    void aBookComesWithItsEditionsAndIsCachedForAMonth() {
        cacheMisses();
        when(hardcover.books(List.of(9L))).thenReturn(List.of(book("hardcover:9")));
        when(hardcover.editions(9L)).thenReturn(List.of());

        Optional<Cached<BookDetail>> r = service.book("hardcover:9");

        assertThat(r).get().extracting(c -> c.value().book().id()).isEqualTo("hardcover:9");
        verify(cache).get(eq("hc:book:9"), eq(CatalogService.BOOK_TTL), eq(BookDetail.class), any());
    }

    @Test
    void editionsAreNotFetchedForABookHardcoverDoesNotHave() {
        cacheMisses();
        when(hardcover.books(List.of(9L))).thenReturn(List.of());
        assertThat(service.book("hardcover:9")).isEmpty();
        verify(hardcover, never()).editions(anyLong());
    }

    @Test
    void bulkProfilesSkipBadIdsDropDuplicatesAndAskInChunksOfFifty() {
        List<String> ids = new ArrayList<>(LongStream.rangeClosed(1, 120).mapToObj(i -> "hardcover:" + i).toList());
        ids.add("hardcover:1");      // duplicate
        ids.add("B00ASIN");          // not a Hardcover id
        when(hardcover.authors(anyCollection())).thenAnswer(inv -> {
            Collection<Long> asked = inv.getArgument(0);
            return asked.stream().map(i -> author("hardcover:" + i)).toList();
        });

        var out = service.authorProfiles(ids);

        assertThat(out).hasSize(120).containsKey("hardcover:120");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> chunks = ArgumentCaptor.forClass(Collection.class);
        verify(hardcover, times(3)).authors(chunks.capture());
        assertThat(chunks.getAllValues()).extracting(Collection::size).containsExactly(50, 50, 20);
        verifyNoInteractions(cache);
    }

    @Test
    void statusReportsTheProviderAndItsRemainingDailyQuota() {
        Instant reset = Instant.parse("2026-11-19T00:00:00Z");
        when(hardcover.isConfigured()).thenReturn(true);
        when(hardcover.quota()).thenReturn(new HardcoverRateLimit.Snapshot(812L, reset));

        CatalogService.Status s = service.status();

        assertThat(s.provider()).isEqualTo("hardcover");
        assertThat(s.configured()).isTrue();
        assertThat(s.dailyRemaining()).isEqualTo(812L);
        assertThat(s.dailyResetAt()).isEqualTo(reset);
    }

    @Test
    void placingManyLibraryBooksAsksInChunksOfFifty() {
        List<Long> ids = LongStream.rangeClosed(1, 120).boxed().toList();
        when(hardcover.books(anyCollection())).thenAnswer(inv -> {
            Collection<Long> asked = inv.getArgument(0);
            return asked.stream().map(i -> book("hardcover:" + i)).toList();
        });

        assertThat(service.booksByHardcoverIds(ids)).hasSize(120);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> chunks = ArgumentCaptor.forClass(Collection.class);
        verify(hardcover, times(3)).books(chunks.capture());
        assertThat(chunks.getAllValues()).extracting(Collection::size).containsExactly(50, 50, 20);
    }

    @Test
    void placingLibraryBooksAndTheWantToReadShelfAreNotCached() {
        when(hardcover.books(List.of(1L, 2L))).thenReturn(List.of(book("hardcover:1"), book("hardcover:2")));
        when(hardcover.wantToRead("user-key", 500)).thenReturn(List.of(book("hardcover:3")));

        assertThat(service.booksByHardcoverIds(List.of(1L, 2L))).hasSize(2);
        assertThat(service.wantToRead("user-key")).hasSize(1);
        verifyNoInteractions(cache);
    }
}
