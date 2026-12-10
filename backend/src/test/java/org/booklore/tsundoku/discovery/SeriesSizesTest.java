package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SeriesSizesTest {

    private static Catalog.SeriesEntry at(Float position) {
        return new Catalog.SeriesEntry(position, null);
    }

    private static CatalogLinkEntity link(String key, String catalogId) {
        CatalogLinkEntity e = mock(CatalogLinkEntity.class);
        when(e.getLocalKey()).thenReturn(key);
        when(e.getCatalogId()).thenReturn(catalogId);
        return e;
    }

    @Test
    void countsTheMainWholeNumberedBooksOnce() {
        // Laundry Files style: novellas at decimals, a duplicate record at 3, a prequel at 0
        List<Catalog.SeriesEntry> entries = Arrays.asList(at(0f), at(1f), at(2f), at(3f), at(3f), at(3.5f), at(4f), at(null));

        assertThat(SeriesSizes.mainCount(entries)).isEqualTo(4);
    }

    @Test
    void announcedBooksAreNotCounted() {
        // Stormlight: five out, #6 to #10 announced for 2031 to 2035 (hl-67n.111)
        List<Catalog.SeriesEntry> entries = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            entries.add(new Catalog.SeriesEntry((float) i, dated(i <= 5 ? 2008 + i * 3 : 2025 + i)));
        }
        entries.add(new Catalog.SeriesEntry(4.5f, dated(2027)));

        assertThat(SeriesSizes.mainCount(entries, 2026)).isEqualTo(5);
        assertThat(SeriesSizes.mainCount(entries, 2031)).isEqualTo(6);
    }

    private static Catalog.Book dated(int year) {
        return new Catalog.Book("hardcover:" + year, "t", null, null, null, year, null, null, List.of(), List.of(), false,
                null, null, List.of(), null);
    }

    @Test
    void sizesComeFromTheLinkedSeriesInTheCacheAndNeverFromTheProvider() {
        CatalogLinkRepository links = mock(CatalogLinkRepository.class);
        CatalogService catalog = mock(CatalogService.class);
        List<CatalogLinkEntity> linked = List.of(link("harry potter", "hardcover:1185"), link("cradle", null), link("daemon", "hardcover:1056"));
        when(links.findByKindAndLocalKeyIn(eq(CatalogLinkEntity.Kind.SERIES), any())).thenReturn(linked);
        List<Catalog.SeriesEntry> seven = java.util.stream.IntStream.rangeClosed(1, 7).mapToObj(i -> at((float) i)).toList();
        when(catalog.cachedSeries("hardcover:1185")).thenReturn(Optional.of(new Catalog.SeriesDetail(null, seven)));
        when(catalog.cachedSeries("hardcover:1056")).thenReturn(Optional.empty());

        Map<String, Integer> sizes = new SeriesSizes(links, catalog).sizes(List.of("Harry Potter", "Cradle", "Daemon", "Unlinked"));

        assertThat(sizes).containsExactly(Map.entry("Harry Potter", 7));
        verify(catalog, never()).series(any());
    }
}
