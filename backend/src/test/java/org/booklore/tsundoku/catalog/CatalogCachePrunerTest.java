package org.booklore.tsundoku.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

import java.time.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CatalogCachePrunerTest {

    @Test
    void removesRowsFetchedMoreThanNinetyDaysAgo() {
        CatalogCacheRepository repo = mock(CatalogCacheRepository.class);
        Instant now = Instant.parse("2026-11-22T04:30:00Z");
        when(repo.deleteFetchedBefore(now.minus(Duration.ofDays(90)))).thenReturn(42);

        int removed = new CatalogCachePruner(repo, Clock.fixed(now, ZoneOffset.UTC)).prune();

        assertThat(removed).isEqualTo(42);
        verify(repo).deleteFetchedBefore(Instant.parse("2026-08-24T04:30:00Z"));
    }

    @Test
    void keepsEveryRowLongerThanTheLongestCacheLifetime() {
        // a stale copy is the fallback while Hardcover is down; pruning must never outrun it
        assertThat(CatalogCachePruner.KEEP).isGreaterThan(CatalogService.BOOK_TTL.multipliedBy(2));
    }

    @Test
    void runsOnceAWeek() throws Exception {
        String cron = CatalogCachePruner.class.getMethod("prune").getAnnotation(Scheduled.class).cron();
        LocalDateTime first = CronExpression.parse(cron).next(LocalDateTime.of(2026, 11, 18, 0, 0));
        LocalDateTime second = CronExpression.parse(cron).next(first);
        assertThat(first.getDayOfWeek()).isEqualTo(DayOfWeek.SUNDAY);
        assertThat(Duration.between(first, second)).isEqualTo(Duration.ofDays(7));
    }
}
