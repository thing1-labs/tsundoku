package org.booklore.tsundoku.catalog;

import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HardcoverRateLimitTest {

    /** A clock that only moves when the limiter "sleeps", so tests run instantly. */
    static final class FakeClock extends Clock {
        Instant now = Instant.parse("2026-11-13T20:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final FakeClock clock = new FakeClock();
    private final List<Duration> sleeps = new ArrayList<>();
    private final HardcoverRateLimit limit = new HardcoverRateLimit(clock) {
        @Override
        void sleep(Duration d) {
            sleeps.add(d);
            clock.now = clock.now.plus(d);
        }
    };

    @Test
    void parsesHardcoversHeaders() {
        var buckets = HardcoverRateLimit.parse("\"Free\";r=9;t=0, \"daily\";r=4992;t=11813");
        assertThat(buckets.get("Free")).containsEntry("r", 9L).containsEntry("t", 0L);
        assertThat(buckets.get("daily")).containsEntry("r", 4992L).containsEntry("t", 11813L);
        assertThat(HardcoverRateLimit.parse("\"daily\";r=x")).isEmpty();
        assertThat(HardcoverRateLimit.parse(null)).isEmpty();
    }

    @Test
    void allowsABurstOfTenThenOnePerSecond() {
        for (int i = 0; i < 10; i++) {
            limit.beforeRequest();
        }
        assertThat(sleeps).isEmpty();
        limit.beforeRequest();
        assertThat(sleeps).containsExactly(Duration.ofSeconds(1));
    }

    @Test
    void stopsAtTheDailyReserveUntilTheReset() {
        limit.observe(List.of("\"daily\";r=" + HardcoverRateLimit.DAILY_RESERVE + ";t=3600"));
        assertThatThrownBy(limit::beforeRequest)
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> {
                    assertThat(e.reason()).isEqualTo(Reason.QUOTA_EXHAUSTED);
                    assertThat(e.retryAfter()).isEqualTo(clock.now.plusSeconds(3600));
                });
        clock.now = clock.now.plusSeconds(3601);
        limit.beforeRequest();
        assertThat(limit.snapshot().dailyRemaining()).isNull();
    }

    @Test
    void aSpentQuotaWithoutAResetTimeIsCheckedAgainLater() {
        for (String header : List.of("\"daily\";r=0", "\"daily\";r=0;t=0", "\"daily\";r=0;t=999999")) {
            limit.observe(List.of(header));
            assertThatThrownBy(limit::beforeRequest)
                    .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> {
                        assertThat(e.reason()).isEqualTo(Reason.QUOTA_EXHAUSTED);
                        assertThat(e.retryAfter()).isEqualTo(clock.now.plus(HardcoverRateLimit.UNKNOWN_RESET));
                    });
            clock.now = clock.now.plus(HardcoverRateLimit.UNKNOWN_RESET).plusSeconds(1);
            limit.beforeRequest(); // lets one request through to learn the real state
        }
    }

    @Test
    void aWaitingRequestDoesNotHoldTheLock() throws Exception {
        java.util.concurrent.CountDownLatch sleeping = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        HardcoverRateLimit blocking = new HardcoverRateLimit(clock) {
            @Override
            void sleep(Duration d) {
                sleeping.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        blocking.onThrottled(5L);
        Thread waiter = Thread.ofPlatform().daemon().start(blocking::beforeRequest);
        try {
            assertThat(sleeping.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var status = java.util.concurrent.CompletableFuture.supplyAsync(blocking::snapshot);
            assertThat(status.get(2, java.util.concurrent.TimeUnit.SECONDS)).isNotNull();
        } finally {
            release.countDown();
            waiter.join(5000);
        }
    }

    @Test
    void waitsOutAnEmptyMinuteBucket() {
        limit.observe(List.of("\"Free\";r=0;t=7, \"daily\";r=4000;t=100"));
        limit.beforeRequest();
        assertThat(sleeps).containsExactly(Duration.ofSeconds(7));
        assertThat(limit.snapshot().dailyRemaining()).isEqualTo(4000);
    }

    @Test
    void refusesToWaitLongerThanTwentySeconds() {
        limit.onThrottled(60L);
        assertThatThrownBy(limit::beforeRequest)
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> assertThat(e.reason()).isEqualTo(Reason.RATE_LIMITED));
    }

    // ---- pace(): upstream's metadata fetches share the per-minute queue ----------------------------

    @Test
    void metadataFetchesAndDiscoveryDrawFromTheSameBurst() {
        for (int i = 0; i < 6; i++) {
            limit.pace();
        }
        for (int i = 0; i < 4; i++) {
            limit.beforeRequest();
        }
        assertThat(sleeps).isEmpty();

        limit.beforeRequest();

        assertThat(sleeps).containsExactly(Duration.ofSeconds(1));
    }

    @Test
    void aMetadataFetchWaitsItsTurnOnceTheBurstIsSpent() {
        for (int i = 0; i < 10; i++) {
            limit.beforeRequest();
        }

        limit.pace();
        limit.pace();

        assertThat(sleeps).containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(1));
    }

    @Test
    void aMetadataFetchIsNotStoppedByTheDailyReserve() {
        limit.observe(List.of("\"daily\";r=" + HardcoverRateLimit.DAILY_RESERVE + ";t=3600"));

        limit.pace(); // the reserve is kept for exactly these requests

        assertThatThrownBy(limit::beforeRequest)
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> assertThat(e.reason()).isEqualTo(Reason.QUOTA_EXHAUSTED));
    }

    @Test
    void aMetadataFetchWaitsOutAThrottleButNeverLongerThanAMinute() {
        limit.onThrottled(60L);

        limit.pace();

        assertThat(sleeps).containsExactly(Duration.ofSeconds(60));
    }
}
