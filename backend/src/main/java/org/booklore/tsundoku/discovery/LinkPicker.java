package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.editions.EditionMatcher;

import java.util.*;
import java.util.regex.Pattern;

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

    private static final Pattern VERSUS = Pattern.compile("\\bvs\\b");
    private static final Pattern LEADING_KIND = Pattern.compile("^(books|chronicles|saga) of (the )?");
    // "book": a file's series field "He Who Fights with Monsters Book" (hl-67n.60)
    private static final Pattern TRAILING_KIND = Pattern.compile(" (saga|trilogy|duology|quartet|series|cycle|chronicles|novels|books?)$");
    private static final Pattern NAME_SEPARATORS = Pattern.compile("\\s*(,|&|;|\\band\\b)\\s*");

    /**
     * A series name without the words that only say it is a series: "Sprawl Trilogy" and "Sprawl",
     * "Babel" and "The Books of Babel", "Alcatraz Versus" and "Alcatraz vs." (hl-67n.60). Words that
     * can name a different series (Legacy, Origins) are kept.
     */
    static String seriesCore(String name) {
        String n = VERSUS.matcher(EditionMatcher.normalize(name)).replaceAll("versus");
        String core = LEADING_KIND.matcher(TRAILING_KIND.matcher(n).replaceFirst("")).replaceFirst("");
        return core.isBlank() ? n : core;
    }

    /**
     * As {@link #seriesCore(String)}, without a leading author's name: files name the series
     * "Shirtaloon - He Who Fights with Monsters" (hl-67n.60). Library authors can be one string
     * for several people ("Shirtaloon, Travis Deverell"), so each name in it is tried.
     */
    static String seriesCore(String name, Collection<String> authors) {
        String n = EditionMatcher.normalize(name);
        for (String author : authors) {
            for (String part : NAME_SEPARATORS.split(author)) {
                String a = EditionMatcher.normalize(part);
                if (!a.isEmpty() && n.startsWith(a + " ") && n.length() > a.length() + 1) {
                    // "Terry Pratchett's Discworld" normalises to "terry pratchett s discworld"
                    String rest = n.substring(a.length() + 1).replaceFirst("^s ", "");
                    return rest.isBlank() ? seriesCore(n) : seriesCore(rest);
                }
            }
        }
        return seriesCore(n);
    }

    /**
     * Like {@link #series}, but for names that differ only in such words. Stricter otherwise: one of
     * our authors must match, and the catalogue must list books in it.
     */
    public static Optional<Catalog.Series> seriesByCore(String localName, Collection<String> localAuthors, List<Catalog.Series> candidates) {
        String core = seriesCore(localName, localAuthors);
        if (core.isEmpty() || localAuthors.isEmpty()) {
            return Optional.empty();
        }
        return candidates.stream()
                .filter(c -> seriesCore(c.name()).equals(core) && books(c) > 0 && byOneOf(c, localAuthors))
                .max(Comparator.comparingInt(LinkPicker::books));
    }

    /** What a person may want to pick from when nothing matched: one of our authors, or a name containing ours. */
    public static List<Catalog.Series> nearMatches(String localName, Collection<String> localAuthors, List<Catalog.Series> candidates) {
        String core = seriesCore(localName, localAuthors);
        Map<String, Catalog.Series> byId = new LinkedHashMap<>();
        candidates.stream().filter(c -> books(c) > 0).filter(c -> nearness(c, core, localAuthors) > 0).forEach(c -> byId.putIfAbsent(c.id(), c));
        return byId.values().stream()
                .sorted(Comparator.<Catalog.Series>comparingInt(c -> nearness(c, core, localAuthors))
                        .thenComparingInt(LinkPicker::books).reversed())
                .limit(6).toList();
    }

    private static int nearness(Catalog.Series c, String core, Collection<String> localAuthors) {
        boolean name = core.length() > 2 && (" " + seriesCore(c.name()) + " ").contains(" " + core + " ");
        boolean author = byOneOf(c, localAuthors);
        return name && author ? 3 : author ? 2 : name ? 1 : 0;
    }

    private static boolean byOneOf(Catalog.Series c, Collection<String> authors) {
        return c.authorName() != null && EditionMatcher.authorsOverlap(List.of(c.authorName()), List.copyOf(authors));
    }

    private static int books(Catalog.Series c) {
        return c.primaryBooksCount() != null ? c.primaryBooksCount() : c.booksCount() != null ? c.booksCount() : 0;
    }
}
