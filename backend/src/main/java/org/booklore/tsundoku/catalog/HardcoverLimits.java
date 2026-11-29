package org.booklore.tsundoku.catalog;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One {@link HardcoverRateLimit} per Hardcover key, shared by everything that calls Hardcover with
 * that key: our catalogue client and upstream's metadata fetch. Keys are held by fingerprint only.
 */
@Component
public class HardcoverLimits {

    private final Clock clock;
    private final Map<String, HardcoverRateLimit> limits = new ConcurrentHashMap<>();

    public HardcoverLimits() {
        this(Clock.systemUTC());
    }

    HardcoverLimits(Clock clock) {
        this.clock = clock;
    }

    public HardcoverRateLimit forKey(String key) {
        return limits.computeIfAbsent(fingerprint(key), f -> new HardcoverRateLimit(clock));
    }

    private static String fingerprint(String key) {
        String k = key.trim();
        if (k.regionMatches(true, 0, "Bearer ", 0, 7)) {
            k = k.substring(7).trim(); // the same key, however it was pasted into Settings
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(k.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
