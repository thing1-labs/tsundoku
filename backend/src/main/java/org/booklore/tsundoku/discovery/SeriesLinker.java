package org.booklore.tsundoku.discovery;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Links the library's series to the catalogue and caches each linked series, a few an hour, so
 * every card on Browse All Series can say "own 5 of 8" (hl-67n.48). Without it a series only
 * gets a size once someone opens its page.
 *
 * <p>Slow on purpose: at most {@link #PER_RUN} series an hour, each one to three requests,
 * through the shared Hardcover limiter, so people browsing never wait behind it. Series with
 * the most books go first. A run stops at the first sign Hardcover will not answer (quota,
 * key, outage); the next run tries again. A series the catalogue does not know is remembered
 * as such and retried after three days, as for a page view.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeriesLinker {

    static final int PER_RUN = 15;

    private final CatalogLinkService links;
    private final CatalogService catalog;

    public record Run(int linked, int notFound, int cached, int failed, boolean stopped) {
    }

    // runs on Spring's scheduler thread, no transaction held across the provider calls
    @Scheduled(initialDelay = 20 * 60_000, fixedDelay = 60 * 60_000)
    public void scheduled() {
        if (!catalog.status().configured()) {
            return;
        }
        Run r = run(PER_RUN);
        if (r.linked() + r.notFound() + r.cached() + r.failed() > 0 || r.stopped()) {
            log.info("Series linking: {} linked, {} not in the catalogue, {} cached, {} failed{}",
                    r.linked(), r.notFound(), r.cached(), r.failed(), r.stopped() ? ", stopped: Hardcover unavailable" : "");
        }
    }

    Run run(int budget) {
        int linked = 0, notFound = 0, cached = 0, failed = 0, used = 0;
        List<String> names = links.seriesNamesByBookCount();
        for (String name : names) {
            if (used >= budget) {
                break;
            }
            Optional<CatalogLinkService.Resolution> known = links.knownSeries(name);
            if (known.isPresent() && (!known.get().found() || catalog.cachedSeries(known.get().catalogId()).isPresent())) {
                continue; // settled: linked and cached, or recently not found
            }
            used++;
            try {
                CatalogLinkService.Resolution r = known.isPresent() ? known.get() : links.series(name, Optional.empty());
                if (!r.found()) {
                    notFound++;
                    continue;
                }
                if (known.isEmpty()) {
                    linked++;
                }
                if (catalog.series(r.catalogId()).isPresent()) {
                    cached++;
                }
            } catch (CatalogUnavailableException e) {
                return new Run(linked, notFound, cached, failed, true);
            } catch (RuntimeException e) {
                // one odd series (deleted mid-run, unexpected data) must not stop the rest
                failed++;
                log.warn("Series linking: '{}' failed: {}", name, e.getMessage());
            }
        }
        return new Run(linked, notFound, cached, failed, false);
    }
}
