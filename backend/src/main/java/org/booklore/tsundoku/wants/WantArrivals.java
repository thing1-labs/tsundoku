package org.booklore.tsundoku.wants;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.booklore.tsundoku.discovery.OwnershipIndex;
import org.booklore.tsundoku.integration.AcquisitionEntity;
import org.booklore.tsundoku.integration.AcquisitionRepository;
import org.booklore.tsundoku.integration.AcquisitionState;
import org.booklore.tsundoku.wants.WantEntity.Formats;
import org.booklore.tsundoku.wants.WantEntity.Status;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Moves wants whose book has arrived off the list and into the history (hl-67n.13.2, Jarod 12-10). A want has arrived
 * when the requester's libraries hold the formats they asked for, or the acquisition tool reported those formats
 * imported: a book delivered inside a collection is not matched by title, and a collection counts (Jarod, 12-10).
 * Open wants only (WANTED, QUEUED); asking again re-opens an arrived one. Every ten minutes, and right after an
 * import is reported.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WantArrivals {

    private static final List<Status> OPEN = List.of(Status.WANTED, Status.QUEUED);

    private final WantRepository wants;
    private final AcquisitionRepository acquisitions;
    private final LocalLibrary localLibrary;
    private final Clock clock = Clock.systemUTC();

    @Scheduled(initialDelay = 2 * 60_000, fixedDelay = 10 * 60_000)
    public void sweepAll() {
        int n = sweep(null);
        if (n > 0) {
            log.info("Wants: {} arrived and moved to the history", n);
        }
    }

    /** Moves the open wants for these books (all books when null) that have arrived; returns how many. */
    @Transactional
    public int sweep(Collection<String> onlyCatalogIds) {
        List<WantEntity> open = onlyCatalogIds == null ? wants.findByStatusIn(OPEN)
                : wants.findByCatalogIdIn(onlyCatalogIds).stream().filter(w -> OPEN.contains(w.getStatus())).toList();
        if (open.isEmpty()) {
            return 0;
        }
        Map<String, Set<String>> imported = new HashMap<>();
        for (AcquisitionEntity a : acquisitions.findByCatalogIdIn(open.stream().map(WantEntity::getCatalogId).collect(Collectors.toSet()))) {
            if (a.getState() == AcquisitionState.IMPORTED) {
                imported.computeIfAbsent(a.getCatalogId(), k -> new HashSet<>()).add(a.getFormat());
            }
        }
        Map<Long, List<WantEntity>> byUser = open.stream().collect(Collectors.groupingBy(WantEntity::getUserId));
        Map<Long, LocalLibrary.UserScope> scopes = localLibrary.scopesOf(byUser.keySet());
        Instant now = clock.instant();
        List<WantEntity> arrived = new ArrayList<>();
        byUser.forEach((userId, ws) -> {
            LocalLibrary.UserScope scope = scopes.get(userId);
            Map<String, OwnershipIndex.Owned> owned = scope == null ? Map.of()
                    : localLibrary.indexFor(scope).match(ws.stream().map(WantService::catalogBook).distinct().toList());
            for (WantEntity w : ws) {
                Set<String> have = new HashSet<>(imported.getOrDefault(w.getCatalogId(), Set.of()));
                OwnershipIndex.Owned o = owned.get(w.getCatalogId());
                if (o != null) {
                    have.addAll(o.formats());
                }
                if (answered(w.getFormats(), have)) {
                    w.setStatus(Status.ARRIVED);
                    w.setArrivedAt(now);
                    arrived.add(w);
                }
            }
        });
        wants.saveAll(arrived);
        return arrived.size();
    }

    /** Whether these formats answer the request; "" is an import report that named no format (the whole book). */
    static boolean answered(Formats asked, Set<String> have) {
        return switch (asked) {
            case ANY -> !have.isEmpty();
            case BOTH -> have.containsAll(Set.of("EBOOK", "AUDIOBOOK"));
            default -> have.contains(asked.name());
        };
    }
}
