package org.booklore.tsundoku.catalog;

import org.booklore.tsundoku.catalog.Catalog.Series;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CatalogCacheTest {

    private final Map<String, CatalogCacheEntity> rows = new HashMap<>();
    private final HardcoverRateLimitTest.FakeClock clock = new HardcoverRateLimitTest.FakeClock();
    private CatalogCache cache;
    private final AtomicInteger loads = new AtomicInteger();
    private static final Series CRADLE = new Series("hardcover:4968", "Cradle", "Will Wight", 13, 12, null);

    @BeforeEach
    void setUp() {
        CatalogCacheRepository repo = mock(CatalogCacheRepository.class);
        when(repo.findById(anyString())).thenAnswer(i -> Optional.ofNullable(rows.get(i.<String>getArgument(0))));
        when(repo.save(any())).thenAnswer(i -> {
            CatalogCacheEntity e = i.getArgument(0);
            rows.put(e.getCacheKey(), e);
            return e;
        });
        cache = new CatalogCache(repo, JsonMapper.builder().build(), clock);
    }

    private Optional<CatalogCache.Cached<Series>> get() {
        return cache.get("series:4968", Duration.ofDays(7), Series.class, () -> {
            loads.incrementAndGet();
            return Optional.of(CRADLE);
        });
    }

    @Test
    void servesFreshEntriesWithoutLoading() {
        get();
        clock.now = clock.now.plus(Duration.ofDays(6));
        assertThat(get()).hasValueSatisfying(c -> {
            assertThat(c.value()).isEqualTo(CRADLE);
            assertThat(c.stale()).isFalse();
        });
        assertThat(loads).hasValue(1);
    }

    @Test
    void reloadsExpiredEntries() {
        get();
        clock.now = clock.now.plus(Duration.ofDays(8));
        get();
        assertThat(loads).hasValue(2);
    }

    @Test
    void servesAStaleCopyWhenTheProviderFails() {
        get();
        clock.now = clock.now.plus(Duration.ofDays(30));
        var result = cache.get("series:4968", Duration.ofDays(7), Series.class, () -> {
            throw new CatalogUnavailableException(Reason.QUOTA_EXHAUSTED, "quota");
        });
        assertThat(result).hasValueSatisfying(c -> {
            assertThat(c.value()).isEqualTo(CRADLE);
            assertThat(c.stale()).isTrue();
            assertThat(c.problem()).isEqualTo(Reason.QUOTA_EXHAUSTED);
        });
    }

    @Test
    void rethrowsWhenThereIsNoCopy() {
        assertThatThrownBy(() -> cache.get("series:1", Duration.ofDays(7), Series.class, () -> {
            throw new CatalogUnavailableException(Reason.KEY_REJECTED, "key");
        })).isInstanceOf(CatalogUnavailableException.class);
    }

    // ---- "not found" is remembered for a day (hl-67n.24) ----

    private Optional<CatalogCache.Cached<Series>> getMissing(Duration ttl) {
        return cache.get("series:2", ttl, Series.class, () -> {
            loads.incrementAndGet();
            return Optional.empty();
        });
    }

    @Test
    void aMissingIdIsAskedForOnceADayNotOnEveryView() {
        assertThat(getMissing(Duration.ofDays(7))).isEmpty();
        clock.now = clock.now.plus(Duration.ofHours(23));
        assertThat(getMissing(Duration.ofDays(7))).isEmpty();
        assertThat(loads).hasValue(1);

        clock.now = clock.now.plus(Duration.ofHours(2));
        getMissing(Duration.ofDays(7));
        assertThat(loads).hasValue(2);
    }

    @Test
    void aShorterLifetimeAlsoShortensTheNotFoundMemory() {
        getMissing(Duration.ofHours(1));
        clock.now = clock.now.plus(Duration.ofHours(2));
        getMissing(Duration.ofHours(1));
        assertThat(loads).hasValue(2);
    }

    @Test
    void anIdThatAppearsLaterIsFoundOnceTheMemoryExpires() {
        getMissing(Duration.ofDays(7));
        clock.now = clock.now.plus(Duration.ofDays(2));
        assertThat(cache.get("series:2", Duration.ofDays(7), Series.class, () -> Optional.of(CRADLE)))
                .hasValueSatisfying(c -> assertThat(c.value()).isEqualTo(CRADLE));
        assertThat(rows.get("series:2").getPayload()).isNotEqualTo(CatalogCache.NOT_FOUND);
    }

    @Test
    void aRememberedNotFoundIsNotAStaleCopyDuringAnOutage() {
        getMissing(Duration.ofDays(7));
        clock.now = clock.now.plus(Duration.ofDays(2));
        assertThatThrownBy(() -> cache.get("series:2", Duration.ofDays(7), Series.class, () -> {
            throw new CatalogUnavailableException(Reason.QUOTA_EXHAUSTED, "quota");
        })).isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    void aBookThatDisappearsReplacesItsCopyWithNotFound() {
        get();
        clock.now = clock.now.plus(Duration.ofDays(8));
        cache.get("series:4968", Duration.ofDays(7), Series.class, Optional::empty);
        assertThat(rows.get("series:4968").getPayload()).isEqualTo(CatalogCache.NOT_FOUND);
    }
}
