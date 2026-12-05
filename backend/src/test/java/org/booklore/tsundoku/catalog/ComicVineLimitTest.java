package org.booklore.tsundoku.catalog;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ComicVineLimitTest {

    @Test
    void stopsAtTheHourlyShare() {
        ComicVineLimit limit = new ComicVineLimit(new ComicVineCatalogClientTest.Ticking());
        for (int i = 0; i < ComicVineLimit.PER_HOUR; i++) {
            limit.beforeRequest();
        }
        // the ticking clock has moved 25 minutes: the hour isn't over
        assertThatThrownBy(limit::beforeRequest).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> org.assertj.core.api.Assertions.assertThat(e.reason()).isEqualTo(CatalogUnavailableException.Reason.QUOTA_EXHAUSTED));
    }

    @Test
    void afterAThrottleNothingGoesOutForAnHour() {
        ComicVineLimit limit = new ComicVineLimit(Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneOffset.UTC));
        limit.onThrottled();
        assertThatThrownBy(limit::beforeRequest).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> org.assertj.core.api.Assertions.assertThat(e.reason()).isEqualTo(CatalogUnavailableException.Reason.RATE_LIMITED));
    }
}
