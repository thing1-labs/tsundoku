package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.editions.EditionMatcher;

import java.util.*;

/**
 * Picks which catalogue author or series a library author or series is. Pure; unit-tested.
 *
 * <p>Hardcover has duplicate author records (Will Wight exists twice), so among authors with the
 * same name we prefer the one whose best-known books are in our library, then the one with most books.
 */
public final class LinkPicker {

    private LinkPicker() {
    }

    /** "Wight, Will" → "will wight"; "J.N. Chaney" → "j n chaney". */
    public static String personKey(String name) {
        if (name == null) {
            return "";
        }
        String n = name.trim();
        int comma = n.indexOf(',');
        if (comma > 0 && n.indexOf(',', comma + 1) < 0) {
            n = n.substring(comma + 1).trim() + " " + n.substring(0, comma).trim();
        }
        return EditionMatcher.normalize(n);
    }

    public static Optional<Catalog.Author> author(String localName, Collection<String> localTitles, List<Catalog.Author> candidates) {
        String key = personKey(localName);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        Set<String> titles = new HashSet<>();
        for (String t : localTitles) {
            titles.add(EditionMatcher.coreTitle(t));
        }
        return candidates.stream()
                .filter(c -> personKey(c.name()).equals(key))
                .max(Comparator.<Catalog.Author>comparingLong(c -> c.knownFor().stream()
                                .filter(t -> titles.contains(EditionMatcher.coreTitle(t))).count())
                        .thenComparingInt(c -> c.booksCount() == null ? 0 : c.booksCount()));
    }

    /**
     * A series with the same name by one of our authors, the biggest first. When we know no author
     * for the series, only a single same-named candidate is accepted.
     */
    public static Optional<Catalog.Series> series(String localName, Collection<String> localAuthors, List<Catalog.Series> candidates) {
        String key = EditionMatcher.normalize(localName);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        List<Catalog.Series> sameName = candidates.stream().filter(c -> EditionMatcher.normalize(c.name()).equals(key)).toList();
        List<String> authors = List.copyOf(localAuthors);
        if (authors.isEmpty()) {
            return sameName.size() == 1 ? Optional.of(sameName.getFirst()) : Optional.empty();
        }
        return sameName.stream()
                .filter(c -> c.authorName() != null && EditionMatcher.authorsOverlap(List.of(c.authorName()), authors))
                .max(Comparator.comparingInt(c -> c.primaryBooksCount() != null ? c.primaryBooksCount()
                        : c.booksCount() != null ? c.booksCount() : 0));
    }
}
