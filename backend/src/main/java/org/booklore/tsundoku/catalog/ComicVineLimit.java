package org.booklore.tsundoku.catalog;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Tsundoku (hl-67n.60): keeps our ComicVine use inside its published limits: 200 requests per
 * resource per hour, and no bursts (ComicVine blocks clients that fire requests back to back).
 * We stay at one request every two seconds and 150 an hour across all resources, which leaves
 * room for upstream's ComicVine metadata fetch on the same key.
 */
public class ComicVineLimit {

    static final Duration SPACING = Duration.ofSeconds(2);
    static final int PER_HOUR = 150;
    private static final Duration HOUR = Duration.ofHours(1);

    private final Clock clock;
    private final Deque<Instant> sent = new ArrayDeque<>();
    private Instant blockedUntil = Instant.MIN;

    public ComicVineLimit(Clock clock) {
        this.clock = clock;
    }

    /** Waits for the spacing, or throws when the hour's share is spent or ComicVine told us to stop. */
    public void beforeRequest() {
        Duration wait;
        synchronized (this) {
            Instant now = clock.instant();
            if (now.isBefore(blockedUntil)) {
                throw new CatalogUnavailableException(CatalogUnavailableException.Reason.RATE_LIMITED,
                        "ComicVine asked us to slow down", blockedUntil);
            }
            while (!sent.isEmpty() && !sent.peekFirst().isAfter(now.minus(HOUR))) {
                sent.pollFirst();
            }
            if (sent.size() >= PER_HOUR) {
                throw new CatalogUnavailableException(CatalogUnavailableException.Reason.QUOTA_EXHAUSTED,
                        "ComicVine's hourly request share is used up", sent.peekFirst().plus(HOUR));
            }
            Instant slot = sent.isEmpty() ? now : max(now, sent.peekLast().plus(SPACING));
            sent.addLast(slot); // the place is taken before waiting, so callers queue in order
            wait = Duration.between(now, slot);
        }
        if (!wait.isZero()) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CatalogUnavailableException(CatalogUnavailableException.Reason.UNAVAILABLE, "Interrupted");
            }
        }
    }

    /** ComicVine said "rate limit exceeded": stop for the rest of the hour. */
    public synchronized void onThrottled() {
        blockedUntil = clock.instant().plus(HOUR);
    }

    private static Instant max(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
