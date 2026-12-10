package org.booklore.tsundoku.discovery;

import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.editions.EditionMatcher;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * How many books a series has, for the cards on Browse All Series (hl-67n.37): "Own 5 of 8" needs
 * the whole series, which the library alone never knows. Comes from the catalogue series a
 * series is linked to, counting the main, whole-numbered entries once each, as the series page
 * does. Cache only: a page listing 90 series must not make 90 provider calls; a series gets a
 * size once someone has opened its page (or a later fill job has linked it).
 */
@Service
@RequiredArgsConstructor
public class SeriesSizes {

    static final int MAX_NAMES = 2000;

    private final CatalogLinkRepository links;
    private final CatalogService catalog;

    /** Series name as the library spells it -> number of main books, for the names that have one. */
    public Map<String, Integer> sizes(Collection<String> names) {
        Map<String, String> keyByName = new LinkedHashMap<>();
        names.stream().filter(Objects::nonNull).distinct().limit(MAX_NAMES)
                .forEach(n -> {
                    String key = EditionMatcher.normalize(n);
                    if (!key.isEmpty()) {
                        keyByName.put(n, key);
                    }
                });
        Map<String, String> catalogByKey = new HashMap<>();
        for (CatalogLinkEntity link : links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.SERIES, keyByName.values())) {
            if (link.getCatalogId() != null) {
                catalogByKey.put(link.getLocalKey(), link.getCatalogId());
            }
        }
        Map<String, Integer> sizeByCatalog = new HashMap<>();
        Map<String, Integer> out = new LinkedHashMap<>();
        keyByName.forEach((name, key) -> {
            String catalogId = catalogByKey.get(key);
            if (catalogId == null) {
                return;
            }
            Integer size = sizeByCatalog.computeIfAbsent(catalogId,
                    id -> catalog.cachedSeries(id).map(d -> mainCount(d.entries())).orElse(0));
            if (size > 0) {
                out.put(name, size);
            }
        });
        return out;
    }

    static int mainCount(List<Catalog.SeriesEntry> entries) {
        return mainCount(entries, Announced.thisYear());
    }

    /** Announced books do not make a series longer (hl-67n.111). */
    static int mainCount(List<Catalog.SeriesEntry> entries, int thisYear) {
        return (int) entries.stream()
                .filter(e -> !Announced.is(e.book(), thisYear))
                .map(Catalog.SeriesEntry::position)
                .filter(p -> p != null && p >= 1 && p == Math.floor(p))
                .distinct()
                .count();
    }
}
