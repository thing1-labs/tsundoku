package org.booklore.tsundoku.wants;

import lombok.extern.slf4j.Slf4j;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.booklore.tsundoku.wants.WantEntity.Status;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A want keeps the title, authors and year the book had on Hardcover when it was added, and both the queue feed
 * (what acquisition tools search for) and the "is it in the library?" match use them. Hardcover's record changes:
 * The Rise and Fall of D.O.D.O. carried its Russian title there for a while, so its want showed, would have been
 * searched for, and failed to match the library copy in Russian (hl-67n.107). This copies the current record over
 * the wants that are still open, soon after start and then daily.
 */
@Slf4j
@Component
public class WantTitleRefresher {

    private final WantRepository wants;
    private final CatalogService catalog;
    private final TransactionTemplate tx;

    public WantTitleRefresher(WantRepository wants, CatalogService catalog, TransactionTemplate tx) {
        this.wants = wants;
        this.catalog = catalog;
        this.tx = tx;
    }

    @Scheduled(initialDelay = 5 * 60_000, fixedDelay = 24 * 60 * 60_000)
    public void scheduled() {
        try {
            refresh();
        } catch (CatalogUnavailableException e) {
            log.info("Want title refresh skipped, Hardcover unavailable: {}", e.getMessage());
        }
    }

    /** Returns how many wants changed. Hardcover is read before the transaction (the pool has 5 connections). */
    public int refresh() {
        List<Long> ids = wants.findAll().stream()
                .filter(w -> w.getStatus() != Status.DECLINED)
                .map(w -> HardcoverMapper.parseId(w.getCatalogId()))
                .filter(OptionalLong::isPresent).map(OptionalLong::getAsLong)
                .distinct().toList();
        if (ids.isEmpty()) {
            return 0;
        }
        Map<String, Catalog.Book> current = catalog.booksByHardcoverIds(ids).stream()
                .collect(Collectors.toMap(Catalog.Book::id, Function.identity(), (a, b) -> a));
        Integer changed = tx.execute(status -> {
            int n = 0;
            for (WantEntity w : wants.findByCatalogIdIn(current.keySet())) {
                if (w.getStatus() != Status.DECLINED && WantService.takeCurrent(w, current.get(w.getCatalogId()))) {
                    wants.save(w);
                    n++;
                }
            }
            return n;
        });
        int n = changed == null ? 0 : changed;
        log.info("Want title refresh: {} books looked up, {} wants updated", ids.size(), n);
        return n;
    }
}
