package org.booklore.tsundoku.matching;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.booklore.model.dto.Book;
import org.booklore.model.dto.BookMetadata;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;

/**
 * Tsundoku (hl-67n.22): keeps the latest result each provider's fetch dropped for a book, for the
 * Rejected list on the Review Matches page. A later accepted result from that provider removes it.
 *
 * <p>Writes go through a TransactionTemplate: the pool runs with auto-commit off, and this bean is
 * called through a static hook, not through its Spring proxy.
 */
@Component
public class MatchRejections implements MatchRefresh.Outcome {

    static final int TITLE_MAX = 512;
    static final int REASON_MAX = 255;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    @Autowired
    public MatchRejections(JdbcTemplate jdbc, TransactionTemplate tx) {
        this(jdbc, tx, Clock.systemUTC());
    }

    MatchRejections(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    @PostConstruct
    void register() {
        MatchRefresh.reportTo(this);
    }

    @PreDestroy
    void unregister() {
        MatchRefresh.stopReportingTo(this);
    }

    @Override
    public void accepted(Book book, BookMetadata fetched) {
        tx.executeWithoutResult(s -> jdbc.update(
                "DELETE FROM tsundoku_match_rejection WHERE book_id = ? AND provider = ?",
                book.getId(), provider(fetched)));
    }

    @Override
    public void rejected(Book book, BookMetadata fetched, String reason) {
        Long id = book.getId();
        String provider = provider(fetched);
        tx.executeWithoutResult(s -> {
            jdbc.update("DELETE FROM tsundoku_match_rejection WHERE book_id = ? AND provider = ?", id, provider);
            jdbc.update("INSERT INTO tsundoku_match_rejection (book_id, provider, their_title, reason, rejected_at)"
                            + " VALUES (?, ?, ?, ?, ?)",
                    id, provider, cut(fetched.getTitle(), TITLE_MAX), cut(reason, REASON_MAX),
                    Timestamp.from(clock.instant()));
        });
    }

    private static String provider(BookMetadata fetched) {
        return fetched.getProvider() == null ? "Unknown" : fetched.getProvider().name();
    }

    static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
