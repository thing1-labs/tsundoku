package org.booklore.tsundoku.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Failed-password limits for the device logins (OPDS, Komga API, KOReader sync), hl-67n.14.
 * Upstream limits the web login (AuthRateLimitService) but these check passwords with no limit,
 * so a password could be guessed there instead. Same policy as upstream's: 5 failures per
 * 15 minutes, counted per address and per user name; a success clears both. Each kind of login has
 * its own counters, since OPDS and KOReader accounts are separate from web accounts.
 */
@Slf4j
@Component
public class CredentialThrottle {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);

    private final Cache<String, AtomicInteger> failures = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(WINDOW)
            .build();

    public boolean isBlocked(String kind, String ip, String username) {
        return count(key(kind, "ip", ip)) >= MAX_FAILURES || (username != null && count(key(kind, "user", username)) >= MAX_FAILURES);
    }

    public void failed(String kind, String ip, String username) {
        int n = failures.get(key(kind, "ip", ip), k -> new AtomicInteger()).incrementAndGet();
        if (username != null) {
            failures.get(key(kind, "user", username), k -> new AtomicInteger()).incrementAndGet();
        }
        if (n == MAX_FAILURES) {
            log.warn("{} login: {} failed attempts from {}; refusing that address for {} minutes", kind, n, ip, WINDOW.toMinutes());
        }
    }

    public void succeeded(String kind, String ip, String username) {
        failures.invalidate(key(kind, "ip", ip));
        if (username != null) {
            failures.invalidate(key(kind, "user", username));
        }
    }

    private int count(String key) {
        AtomicInteger n = failures.getIfPresent(key);
        return n == null ? 0 : n.get();
    }

    private static String key(String kind, String what, String value) {
        return kind + ":" + what + ":" + (value == null ? "" : value.trim().toLowerCase(Locale.ROOT));
    }
}
