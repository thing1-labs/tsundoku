package org.booklore.tsundoku.publicdomain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * How a stored catalogue (Gutenberg, LibriVox) is searched (hl-67n.106.1.13, Jarod 12-10: closer matches first).
 * Every word of the query must be in the title or the authors, so "Metamorphosis Kafka" finds Kafka's book. Results
 * are ranked: the exact title, then titles that start with the query, then by how many words start a word of the
 * title (above the authors), so "Alice" puts Alice's Adventures before "Malice". Ties: shorter titles, then A to Z.
 */
record CatalogSearch(String where, List<Object> whereArgs, String order, List<Object> orderArgs) {

    static final int MAX_WORDS = 6;

    /** For a query; a blank one matches everything, in title order. */
    static CatalogSearch of(String query) {
        String q = query == null ? "" : query.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        List<String> words = q.isEmpty() ? List.of()
                : Arrays.stream(q.split(" ")).distinct().limit(MAX_WORDS).map(CatalogSearch::escape).toList();
        if (words.isEmpty()) {
            return new CatalogSearch("", List.of(), " ORDER BY t.title", List.of());
        }
        StringBuilder where = new StringBuilder();
        List<Object> whereArgs = new ArrayList<>();
        StringBuilder score = new StringBuilder("(CASE WHEN LOWER(t.title) = ? THEN 100 ELSE 0 END)"
                + " + (CASE WHEN LOWER(t.title) LIKE ? THEN 50 ELSE 0 END)");
        List<Object> orderArgs = new ArrayList<>(List.of(q, escape(q) + "%"));
        for (String w : words) {
            where.append(" AND (LOWER(t.title) LIKE ? OR LOWER(t.authors) LIKE ?)");
            whereArgs.add("%" + w + "%");
            whereArgs.add("%" + w + "%");
            score.append(" + (CASE WHEN LOWER(t.title) LIKE ? OR LOWER(t.title) LIKE ? THEN 4 ELSE 0 END)")
                    .append(" + (CASE WHEN LOWER(t.authors) LIKE ? OR LOWER(t.authors) LIKE ? THEN 3 ELSE 0 END)");
            orderArgs.addAll(List.of(w + "%", "% " + w + "%", w + "%", "% " + w + "%"));
        }
        return new CatalogSearch(where.toString(), whereArgs,
                " ORDER BY " + score + " DESC, CHAR_LENGTH(t.title), t.title", orderArgs);
    }

    /** A word for LIKE: its own %, _ and backslash match only themselves. */
    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
