package org.booklore.tsundoku.state;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Named values the fork keeps between runs (table tsundoku_state). */
@Component
public class TsundokuState {

    private final JdbcTemplate jdbc;

    public TsundokuState(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<String> get(String name) {
        List<String> rows = jdbc.queryForList("SELECT value FROM tsundoku_state WHERE name = ?", String.class, name);
        return rows.stream().findFirst();
    }

    public Optional<Long> getLong(String name) {
        return get(name).flatMap(v -> {
            try {
                return Optional.of(Long.valueOf(v));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        });
    }

    /**
     * Opens its own transaction when the caller has none: the connection pool runs with auto-commit off,
     * so a write outside a transaction is rolled back when the connection goes back to the pool.
     */
    @Transactional
    public void set(String name, String value) {
        jdbc.update("INSERT INTO tsundoku_state (name, value, updated_at) VALUES (?, ?, ?)"
                        + " ON DUPLICATE KEY UPDATE value = VALUES(value), updated_at = VALUES(updated_at)",
                name, value, Timestamp.from(Instant.now()));
    }
}
