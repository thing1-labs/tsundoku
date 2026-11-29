package org.booklore.tsundoku.report;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecentRequestsTest {

    private static final Logger log = LoggerFactory.getLogger(RecentRequestsTest.class);
    private final RecentRequests recent = new RecentRequests();

    @BeforeEach
    void attach() {
        recent.attach();
    }

    @AfterEach
    void detach() {
        recent.detach();
        MDC.clear();
    }

    private static RecentRequests.Entry entry(String id, String path) {
        return new RecentRequests.Entry(id, Instant.now(), "GET", path, 500, 12, List.of());
    }

    @Test
    void warningsLoggedDuringARequestAreAttachedToItRedacted() {
        MDC.put(RequestIds.MDC_KEY, "aaa111");
        log.info("not kept: below WARN");
        log.warn("Hardcover refused apikey=secret123456 for reader@example.org");
        log.error("Unable to parse EPUB", new IllegalStateException("not a zip"));
        MDC.remove(RequestIds.MDC_KEY);
        log.error("outside any request: not kept");
        recent.record(7L, entry("aaa111", "/api/v1/epub/3/info"));

        List<RecentRequests.Entry> mine = recent.forUser(7L);

        assertThat(mine).hasSize(1);
        assertThat(mine.getFirst().log()).hasSize(2);
        assertThat(mine.getFirst().log().get(0)).contains("WARN RecentRequestsTest: Hardcover refused apikey=[hidden] for [email]");
        assertThat(mine.getFirst().log().get(1)).contains("Unable to parse EPUB | java.lang.IllegalStateException: not a zip");
    }

    @Test
    void eachUserSeesOnlyTheirOwnLastTwentyNewestFirst() {
        for (int i = 0; i < 25; i++) {
            recent.record(7L, entry("r" + i, "/api/v1/books/" + i));
        }
        recent.record(8L, entry("other", "/api/v1/books/99"));

        List<RecentRequests.Entry> mine = recent.forUser(7L);

        assertThat(mine).hasSize(RecentRequests.PER_USER);
        assertThat(mine.getFirst().id()).isEqualTo("r24");
        assertThat(mine).extracting(RecentRequests.Entry::id).doesNotContain("other", "r0");
        assertThat(recent.forUser(9L)).isEmpty();
    }

    @Test
    void requestIdsAreShortAndDiffer() {
        assertThat(RequestIds.newId()).hasSize(12).isNotEqualTo(RequestIds.newId());
    }
}
