package org.booklore.tsundoku.matching;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.booklore.tsundoku.state.TsundokuState;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

/**
 * Tsundoku (hl-67n.22): the Review Matches page. Three lists, each a book to look at with Fix Match
 * or a fresh fetch:
 * <ul>
 *   <li><b>Suspect:</b> the stored, unlocked Hardcover id is a book whose title is not ours. Found
 *   by {@link #checkSuspects()}, which asks Hardcover for every such id (50 per request).</li>
 *   <li><b>Unmatched:</b> no Hardcover id at all.</li>
 *   <li><b>Rejected:</b> the last fetch got a result and dropped it because it didn't look like our
 *   book ({@link MatchRejections}).</li>
 * </ul>
 * A locked id is the user's own choice (Fix Match), so it is never listed as suspect.
 */
@Service
public class MatchReviewService {

    static final String CHECKED_AT = "match-review.suspects.checked-at";

    public record Row(long bookId, String title, List<String> authors, String hardcoverBookId,
                      String provider, String theirTitle, String reason, Instant at) {
    }

    public record Review(List<Row> suspects, List<Row> unmatched, List<Row> rejected,
                         Instant suspectsCheckedAt, boolean hardcoverConfigured) {
    }

    public record CheckResult(int checked, int suspects) {
    }

    private record Ours(long bookId, String title, String hardcoverBookId) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final CatalogService catalog;
    private final TsundokuState state;
    private final Clock clock;

    @Autowired
    public MatchReviewService(JdbcTemplate jdbc, TransactionTemplate tx, CatalogService catalog, TsundokuState state) {
        this(jdbc, tx, catalog, state, Clock.systemUTC());
    }

    MatchReviewService(JdbcTemplate jdbc, TransactionTemplate tx, CatalogService catalog, TsundokuState state, Clock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.catalog = catalog;
        this.state = state;
        this.clock = clock;
    }

    public Review review() {
        return tx.execute(s -> {
            Map<Long, List<String>> authors = authors();
            List<Row> suspects = jdbc.query("""
                            SELECT b.id, m.title, m.hardcover_book_id, s.their_title, s.checked_at
                            FROM tsundoku_match_suspect s
                            JOIN book b ON b.id = s.book_id
                            JOIN book_metadata m ON m.book_id = b.id
                            WHERE (b.deleted IS NULL OR b.deleted = FALSE)
                              AND m.hardcover_book_id = s.hardcover_book_id
                              AND (m.hardcover_book_id_locked IS NULL OR m.hardcover_book_id_locked = FALSE)
                            ORDER BY m.title""",
                    (rs, i) -> new Row(rs.getLong(1), rs.getString(2), authors.getOrDefault(rs.getLong(1), List.of()),
                            rs.getString(3), "Hardcover", rs.getString(4),
                            rs.getString(4) == null ? "Hardcover has no book with this id" : "Hardcover's book has another title",
                            instant(rs.getTimestamp(5))));
            List<Row> unmatched = jdbc.query("""
                            SELECT b.id, m.title
                            FROM book b
                            JOIN book_metadata m ON m.book_id = b.id
                            WHERE (b.deleted IS NULL OR b.deleted = FALSE)
                              AND (m.hardcover_book_id IS NULL OR TRIM(m.hardcover_book_id) = '')
                            ORDER BY m.title""",
                    (rs, i) -> new Row(rs.getLong(1), rs.getString(2), authors.getOrDefault(rs.getLong(1), List.of()),
                            null, null, null, null, null));
            List<Row> rejected = jdbc.query("""
                            SELECT b.id, m.title, m.hardcover_book_id, r.provider, r.their_title, r.reason, r.rejected_at
                            FROM tsundoku_match_rejection r
                            JOIN book b ON b.id = r.book_id
                            JOIN book_metadata m ON m.book_id = b.id
                            WHERE (b.deleted IS NULL OR b.deleted = FALSE)
                            ORDER BY r.rejected_at DESC""",
                    (rs, i) -> new Row(rs.getLong(1), rs.getString(2), authors.getOrDefault(rs.getLong(1), List.of()),
                            rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                            instant(rs.getTimestamp(7))));
            Instant checkedAt = state.get(CHECKED_AT).map(Instant::parse).orElse(null);
            return new Review(suspects, unmatched, rejected, checkedAt, catalog.status().configured());
        });
    }

    /**
     * Asks Hardcover for every stored, unlocked Hardcover id and lists the books whose id names a
     * different title (or no book at all). One request per 50 books, through the Hardcover limiter;
     * a failed request ends the check with nothing replaced.
     */
    public synchronized CheckResult checkSuspects() {
        if (!catalog.status().configured()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Hardcover is not set up");
        }
        List<Ours> ours = tx.execute(s -> jdbc.query("""
                        SELECT b.id, m.title, TRIM(m.hardcover_book_id)
                        FROM book b
                        JOIN book_metadata m ON m.book_id = b.id
                        WHERE (b.deleted IS NULL OR b.deleted = FALSE)
                          AND m.hardcover_book_id IS NOT NULL AND TRIM(m.hardcover_book_id) <> ''
                          AND (m.hardcover_book_id_locked IS NULL OR m.hardcover_book_id_locked = FALSE)""",
                (rs, i) -> new Ours(rs.getLong(1), rs.getString(2), rs.getString(3))));
        Map<Long, List<Ours>> byId = new LinkedHashMap<>();
        List<Ours> notANumber = new ArrayList<>();
        for (Ours o : ours) {
            Long id = parse(o.hardcoverBookId());
            if (id == null) {
                notANumber.add(o);
            } else {
                byId.computeIfAbsent(id, k -> new ArrayList<>()).add(o);
            }
        }
        Map<Long, Catalog.Book> theirs = new HashMap<>();
        for (Catalog.Book b : catalog.booksByHardcoverIds(List.copyOf(byId.keySet()))) {
            Long id = parse(b.id().startsWith(HardcoverMapper.PREFIX) ? b.id().substring(HardcoverMapper.PREFIX.length()) : b.id());
            if (id != null) {
                theirs.put(id, b);
            }
        }
        List<Object[]> suspects = new ArrayList<>();
        Timestamp now = Timestamp.from(clock.instant());
        for (Ours o : notANumber) {
            suspects.add(new Object[]{o.bookId(), o.hardcoverBookId(), null, now});
        }
        byId.forEach((id, books) -> {
            Catalog.Book their = theirs.get(id);
            for (Ours o : books) {
                if (their == null) {
                    suspects.add(new Object[]{o.bookId(), o.hardcoverBookId(), null, now});
                } else if (!fits(o.title(), their)) {
                    suspects.add(new Object[]{o.bookId(), o.hardcoverBookId(),
                            MatchRejections.cut(their.title(), MatchRejections.TITLE_MAX), now});
                }
            }
        });
        tx.executeWithoutResult(s -> {
            jdbc.update("DELETE FROM tsundoku_match_suspect");
            if (!suspects.isEmpty()) {
                jdbc.batchUpdate("INSERT INTO tsundoku_match_suspect (book_id, hardcover_book_id, their_title, checked_at)"
                        + " VALUES (?, ?, ?, ?)", suspects);
            }
        });
        state.set(CHECKED_AT, now.toInstant().toString());
        return new CheckResult(ours.size(), suspects.size());
    }

    /** The same test a fetch applies to a Hardcover result: the title agrees and it isn't a book about ours. */
    static boolean fits(String ourTitle, Catalog.Book their) {
        return MatchCheck.titlesAgree(ourTitle, their.title(), their.subtitle())
                && !MatchCheck.isCompanionTo(ourTitle, their.title(), their.subtitle());
    }

    private Map<Long, List<String>> authors() {
        Map<Long, List<String>> out = new HashMap<>();
        jdbc.query("""
                        SELECT am.book_id, a.name
                        FROM book_metadata_author_mapping am
                        JOIN author a ON a.id = am.author_id
                        ORDER BY am.book_id, a.id""",
                rs -> {
                    out.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getString(2));
                });
        return out;
    }

    private static Long parse(String s) {
        try {
            return s == null ? null : Long.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
