package org.booklore.tsundoku.catalog;

import lombok.extern.slf4j.Slf4j;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Read-through cache for provider answers. Fresh entries are served without a request; when the
 * provider fails, an expired entry is served as "stale" with the reason, so pages keep working
 * through quota or network problems.
 *
 * <p>"Not found" is remembered too, for at most a day, so a missing id costs one request a day
 * instead of one per page view (hl-67n.24). Only a day, because a book added to Hardcover
 * should show up soon after.
 */
@Slf4j
@Component
public class CatalogCache {

    /** A value and where it came from. {@code problem} is set when a stale copy stands in. */
    public record Cached<T>(T value, Instant fetchedAt, boolean stale, Reason problem) {
    }

    static final Duration NOT_FOUND_TTL = Duration.ofDays(1);
    /** The payload of a "not found" row. Never valid JSON of a {@link Catalog} record, and the column is NOT NULL. */
    static final String NOT_FOUND = "";

    private final CatalogCacheRepository repository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public CatalogCache(CatalogCacheRepository repository, ObjectMapper objectMapper) {
        this(repository, objectMapper, Clock.systemUTC());
    }

    CatalogCache(CatalogCacheRepository repository, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * Returns the cached value when younger than {@code ttl}, else loads it. A loader that returns
     * empty (nothing found) is remembered for {@link #NOT_FOUND_TTL} or {@code ttl}, whichever is
     * shorter. Rethrows the provider error only when there is no copy at all; a remembered
     * "not found" is not a copy, so an outage still shows as one.
     */
    public <T> Optional<Cached<T>> get(String key, Duration ttl, Class<T> type, Supplier<Optional<T>> loader) {
        Optional<CatalogCacheEntity> stored = repository.findById(key);
        Instant now = clock.instant();
        if (stored.isPresent() && isNotFound(stored.get())) {
            Duration notFoundTtl = ttl.compareTo(NOT_FOUND_TTL) < 0 ? ttl : NOT_FOUND_TTL;
            if (stored.get().getFetchedAt().plus(notFoundTtl).isAfter(now)) {
                return Optional.empty();
            }
        }
        Optional<CatalogCacheEntity> row = stored.filter(r -> !isNotFound(r));
        if (row.isPresent() && row.get().getFetchedAt().plus(ttl).isAfter(now)) {
            Optional<T> parsed = parse(row.get(), type);
            if (parsed.isPresent()) {
                return Optional.of(new Cached<>(parsed.get(), row.get().getFetchedAt(), false, null));
            }
        }
        try {
            Optional<T> loaded = loader.get();
            if (loaded.isPresent()) {
                put(key, loaded.get(), now);
            } else {
                save(new CatalogCacheEntity(key, NOT_FOUND, now));
            }
            return loaded.map(v -> new Cached<>(v, now, false, null));
        } catch (CatalogUnavailableException e) {
            if (row.isPresent()) {
                Optional<T> parsed = parse(row.get(), type);
                if (parsed.isPresent()) {
                    return Optional.of(new Cached<>(parsed.get(), row.get().getFetchedAt(), true, e.reason()));
                }
            }
            throw e;
        }
    }

    /** What is stored for {@code key}, however old, without asking the provider (hl-67n.37). */
    public <T> Optional<T> peek(String key, Class<T> type) {
        return repository.findById(key).filter(r -> !isNotFound(r)).flatMap(r -> parse(r, type));
    }

    public void evict(String key) {
        repository.deleteById(key);
    }

    private void put(String key, Object value, Instant now) {
        try {
            save(new CatalogCacheEntity(key, objectMapper.writeValueAsString(value), now));
        } catch (RuntimeException e) {
            log.warn("Could not cache {}: {}", key, e.getMessage());
        }
    }

    private void save(CatalogCacheEntity row) {
        try {
            repository.save(row);
        } catch (RuntimeException e) {
            log.warn("Could not cache {}: {}", row.getCacheKey(), e.getMessage());
        }
    }

    private static boolean isNotFound(CatalogCacheEntity row) {
        return NOT_FOUND.equals(row.getPayload());
    }

    private <T> Optional<T> parse(CatalogCacheEntity row, Class<T> type) {
        try {
            return Optional.of(objectMapper.readValue(row.getPayload(), type));
        } catch (RuntimeException e) {
            log.warn("Dropping unreadable cache entry {}: {}", row.getCacheKey(), e.getMessage());
            return Optional.empty();
        }
    }
}
