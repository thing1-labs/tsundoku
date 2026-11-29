package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SeriesLinkerTest {

    private final CatalogLinkService links = mock(CatalogLinkService.class);
    private final CatalogService catalog = mock(CatalogService.class);
    private final SeriesLinker linker = new SeriesLinker(links, catalog);

    private static CatalogLinkService.Resolution to(String id) {
        return new CatalogLinkService.Resolution(id, id == null ? null : "S", false);
    }

    private static Optional<Cached<Catalog.SeriesDetail>> fetched() {
        return Optional.of(new Cached<>(new Catalog.SeriesDetail(null, List.of()), Instant.now(), false, null));
    }

    @Test
    void skipsSettledSeriesLinksNewOnesAndCachesLinkedOnesNotYetCached() {
        when(links.seriesNamesByBookCount()).thenReturn(List.of("Done", "Unknown lately", "Linked", "New", "Nowhere"));
        when(links.knownSeries(anyString())).thenReturn(Optional.empty());
        when(links.knownSeries("Done")).thenReturn(Optional.of(to("hardcover:1")));
        when(catalog.cachedSeries("hardcover:1")).thenReturn(Optional.of(new Catalog.SeriesDetail(null, List.of())));
        when(links.knownSeries("Unknown lately")).thenReturn(Optional.of(to(null)));
        when(links.knownSeries("Linked")).thenReturn(Optional.of(to("hardcover:2")));
        when(links.series(eq("New"), any())).thenReturn(to("hardcover:3"));
        when(links.series(eq("Nowhere"), any())).thenReturn(to(null));
        when(catalog.series(anyString())).thenReturn(fetched());

        SeriesLinker.Run r = linker.run(10);

        assertThat(r).isEqualTo(new SeriesLinker.Run(1, 1, 2, 0, false));
        verify(catalog, never()).series("hardcover:1");
        verify(links, never()).series(eq("Linked"), any());
    }

    @Test
    void doesNoMoreThanTheBudgetAndOnlySettledSeriesAreFree() {
        when(links.seriesNamesByBookCount()).thenReturn(List.of("A", "B", "C"));
        when(links.knownSeries(anyString())).thenReturn(Optional.empty());
        when(links.series(anyString(), any())).thenReturn(to("hardcover:9"));
        when(catalog.series(anyString())).thenReturn(fetched());

        assertThat(linker.run(2).linked()).isEqualTo(2);
        verify(links, never()).series(eq("C"), any());
    }

    @Test
    void stopsWhenHardcoverWillNotAnswerAndCarriesOnPastOneBadSeries() {
        when(links.seriesNamesByBookCount()).thenReturn(List.of("Odd", "Fine", "Quota", "Never reached"));
        when(links.knownSeries(anyString())).thenReturn(Optional.empty());
        when(links.series(eq("Odd"), any())).thenThrow(new IllegalStateException("deleted meanwhile"));
        when(links.series(eq("Fine"), any())).thenReturn(to("hardcover:5"));
        when(catalog.series("hardcover:5")).thenReturn(fetched());
        when(links.series(eq("Quota"), any())).thenThrow(
                new CatalogUnavailableException(CatalogUnavailableException.Reason.QUOTA_EXHAUSTED, "spent"));

        SeriesLinker.Run r = linker.run(10);

        assertThat(r).isEqualTo(new SeriesLinker.Run(1, 0, 1, 1, true));
        verify(links, never()).series(eq("Never reached"), any());
    }

    @Test
    void theScheduledRunDoesNothingWithoutAHardcoverKey() {
        when(catalog.status()).thenReturn(new CatalogService.Status("hardcover", false, null, null));
        linker.scheduled();
        verify(links, never()).seriesNamesByBookCount();
    }
}
