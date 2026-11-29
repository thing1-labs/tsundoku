package org.booklore.tsundoku.catalog;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Weekly removal of catalogue cache rows nobody has refreshed in 90 days (hl-67n.24).
 *
 * <p>Every distinct search adds a row and nothing else ever removes one. 90 days is three times
 * the longest lifetime (books, 30 days), so an expired row still stands in as a "stale" copy
 * through a Hardcover outage of up to two months; a row that old is a one-off search.
 */
@Slf4j
@Component
public class CatalogCachePruner {

    static final Duration KEEP = Duration.ofDays(90);

    private final CatalogCacheRepository repository;
    private final Clock clock;

    @Autowired
    public CatalogCachePruner(CatalogCacheRepository repository) {
        this(repository, Clock.systemUTC());
    }

    CatalogCachePruner(CatalogCacheRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    // Sunday 04:30, server time: a fixed time rather than a delay, so restarts do not postpone it.
    @Scheduled(cron = "0 30 4 * * SUN")
    @Transactional
    public int prune() {
        Instant cutoff = clock.instant().minus(KEEP);
        int removed = repository.deleteFetchedBefore(cutoff);
        log.info("Catalogue cache prune: removed {} entries fetched before {}", removed, cutoff);
        return removed;
    }
}
