package org.booklore.tsundoku.catalog;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps one Hardcover key inside its limits, using the IETF RateLimit headers Hardcover sends:
 * <pre>
 * RateLimit-Policy: "Free";q=60;w=60;burst=10, "daily";q=5000;w=86400
 * RateLimit:        "Free";r=9;t=0, "daily";r=4992;t=11813
 * </pre>
 * <ul>
 *   <li><b>Per minute:</b> a token bucket (10 at once, then one per second) so we never get to a 429.</li>
 *   <li><b>Per day:</b> once the daily bucket drops to {@link #DAILY_RESERVE}, discovery stops until
 *       the reset time Hardcover reports. The reserve leaves room for Grimmory's own metadata
 *       fetches, which use the same key.</li>
 * </ul>
 * Approach after Bindery's Hardcover client (MIT), which only trusts an explicit daily bucket.
 */
public class HardcoverRateLimit {

    static final int DAILY_RESERVE = 100;
    private static final int BURST = 10;
    private static final Duration REFILL = Duration.ofSeconds(1);
    private static final Duration MAX_WAIT = Duration.ofSeconds(20);
    private static final Duration MAX_PACE_WAIT = Duration.ofSeconds(60);
    static final Duration UNKNOWN_RESET = Duration.ofHours(1);

    private final Clock clock;
    private double tokens = BURST;
    private Instant lastRefill;
    private Long dailyRemaining;
    private Instant dailyResetAt;
    private Instant throttledUntil;

    public record Snapshot(Long dailyRemaining, Instant dailyResetAt) {
    }

    public HardcoverRateLimit(Clock clock) {
        this.clock = clock;
        this.lastRefill = clock.instant();
    }

    /**
     * Blocks until a request may go out, or throws when the daily quota (minus reserve) is spent.
     * The wait happens outside the lock, so status reads and other callers are not held up; the
     * caller's place in the queue is taken before it waits.
     */
    public void beforeRequest() {
        Duration wait;
        synchronized (this) {
            Instant now = clock.instant();
            if (dailyResetAt != null && !now.isBefore(dailyResetAt)) {
                dailyRemaining = null;
                dailyResetAt = null;
            }
            if (dailyRemaining != null && dailyRemaining <= DAILY_RESERVE) {
                throw new CatalogUnavailableException(CatalogUnavailableException.Reason.QUOTA_EXHAUSTED,
                        "Hardcover's daily request quota is used up", dailyResetAt);
            }
            wait = Duration.ZERO;
            if (throttledUntil != null && now.isBefore(throttledUntil)) {
                wait = Duration.between(now, throttledUntil);
            }
            refill(now);
            if (tokens < 1) {
                Duration forToken = Duration.ofMillis((long) Math.ceil((1 - tokens) * REFILL.toMillis()));
                wait = wait.compareTo(forToken) > 0 ? wait : forToken;
            }
            if (wait.compareTo(MAX_WAIT) > 0) {
                throw new CatalogUnavailableException(CatalogUnavailableException.Reason.RATE_LIMITED,
                        "Hardcover asked us to slow down", now.plus(wait));
            }
            tokens = Math.max(-BURST, tokens - 1); // may go into debt; later callers wait longer
        }
        if (!wait.isZero()) {
            sleep(wait);
        }
    }

    /**
     * For upstream's metadata fetches, which use the same key: takes a place in the same per-minute
     * queue, so the two clients together stay under Hardcover's limit. Unlike {@link #beforeRequest()}
     * it never refuses (a background fetch can wait, and the daily reserve exists for exactly these
     * requests) and it sleeps without holding the lock.
     */
    public void pace() {
        Duration wait;
        synchronized (this) {
            Instant now = clock.instant();
            wait = Duration.ZERO;
            if (throttledUntil != null && now.isBefore(throttledUntil)) {
                wait = Duration.between(now, throttledUntil);
            }
            refill(now);
            if (tokens < 1) {
                Duration forToken = Duration.ofMillis((long) Math.ceil((1 - tokens) * REFILL.toMillis()));
                wait = wait.compareTo(forToken) > 0 ? wait : forToken;
            }
            if (wait.compareTo(MAX_PACE_WAIT) > 0) {
                wait = MAX_PACE_WAIT;
            }
            tokens = Math.max(-BURST, tokens - 1); // may go into debt; later callers wait longer
        }
        if (!wait.isZero()) {
            try {
                sleep(wait);
            } catch (CatalogUnavailableException interrupted) {
                // the thread's interrupt flag is set; the caller decides what to do with it
            }
        }
    }

    /** Reads the RateLimit header values of a response (successful or not). */
    public synchronized void observe(List<String> rateLimitHeaders) {
        if (rateLimitHeaders == null || rateLimitHeaders.isEmpty()) {
            return;
        }
        Map<String, Map<String, Long>> buckets = parse(String.join(",", rateLimitHeaders));
        Map<String, Long> daily = buckets.get("daily");
        if (daily != null && daily.containsKey("r")) {
            dailyRemaining = daily.get("r");
            long reset = daily.getOrDefault("t", 0L);
            // Without a usable reset time, look again after a while: a spent quota with no
            // expiry would otherwise refuse every request until a restart.
            dailyResetAt = clock.instant().plus(reset > 0 && reset <= 86_400 ? Duration.ofSeconds(reset) : UNKNOWN_RESET);
        }
        for (Map.Entry<String, Map<String, Long>> bucket : buckets.entrySet()) {
            if (bucket.getKey().equals("daily")) {
                continue;
            }
            Long remaining = bucket.getValue().get("r");
            if (remaining != null && remaining == 0) {
                long reset = Math.max(1, bucket.getValue().getOrDefault("t", 1L));
                throttledUntil = clock.instant().plusSeconds(Math.min(reset, 60));
            }
        }
    }

    /** A 429 without a usable header: back off briefly. */
    public synchronized void onThrottled(Long retryAfterSeconds) {
        long seconds = retryAfterSeconds == null ? 5 : Math.clamp(retryAfterSeconds, 1, 60);
        throttledUntil = clock.instant().plusSeconds(seconds);
        tokens = 0;
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(dailyRemaining, dailyResetAt);
    }

    /**
     * Parses {@code "Free";r=9;t=0, "daily";r=4992;t=11813} into bucket → (key → value).
     * Malformed entries are skipped.
     */
    static Map<String, Map<String, Long>> parse(String header) {
        Map<String, Map<String, Long>> out = new HashMap<>();
        if (header == null) {
            return out;
        }
        for (String entry : header.split(",")) {
            String[] parts = entry.split(";");
            String name = parts[0].trim().replace("\"", "");
            if (name.isEmpty()) {
                continue;
            }
            Map<String, Long> values = new HashMap<>();
            boolean ok = true;
            for (int i = 1; i < parts.length && ok; i++) {
                String[] kv = parts[i].trim().split("=", 2);
                try {
                    values.put(kv[0].trim(), Long.parseLong(kv[1].trim()));
                } catch (RuntimeException e) {
                    ok = false;
                }
            }
            if (ok) {
                out.put(name, values);
            }
        }
        return out;
    }

    private void refill(Instant now) {
        long elapsed = Duration.between(lastRefill, now).toMillis();
        if (elapsed > 0) {
            tokens = Math.min(BURST, tokens + (double) elapsed / REFILL.toMillis());
            lastRefill = now;
        }
    }

    void sleep(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CatalogUnavailableException(CatalogUnavailableException.Reason.UNAVAILABLE, "Interrupted");
        }
    }
}
