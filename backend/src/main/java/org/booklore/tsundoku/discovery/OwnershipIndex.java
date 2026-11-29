package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.booklore.tsundoku.editions.EditionCandidate;
import org.booklore.tsundoku.editions.EditionMatcher;

import java.util.*;

/**
 * Answers "do we already have this catalogue book?" for a set of library books.
 *
 * <p>Evidence, strongest first: the same Hardcover book id; a shared ISBN; the same main title
 * by an overlapping author; and, only for library books no title matched, the same series
 * number by an overlapping author. Series numbers come last because library metadata gets them
 * wrong more often than titles (a #7 tagged as #1 would otherwise "own" book 1).
 */
public final class OwnershipIndex {

    /** The library books that are this catalogue book, and which formats we have of it. */
    public record Owned(List<Long> bookIds, Set<String> formats) {
    }

    private final Map<String, List<LocalBook>> byHardcoverId = new HashMap<>();
    private final Map<String, List<LocalBook>> byIsbn = new HashMap<>();
    private final Map<String, List<LocalBook>> byTitle = new HashMap<>();
    private final Map<String, List<LocalBook>> bySeries = new HashMap<>();

    public OwnershipIndex(Collection<LocalBook> books) {
        for (LocalBook b : books) {
            if (b.hardcoverBookId() != null && !b.hardcoverBookId().isBlank()) {
                byHardcoverId.computeIfAbsent(HardcoverMapper.id(b.hardcoverBookId().trim()), k -> new ArrayList<>()).add(b);
            }
            for (String isbn : normIsbns(b.isbns())) {
                byIsbn.computeIfAbsent(isbn, k -> new ArrayList<>()).add(b);
            }
            for (String key : EditionMatcher.titleKeys(candidate(b.title()))) {
                byTitle.computeIfAbsent(key, k -> new ArrayList<>()).add(b);
            }
            if (b.seriesName() != null && !b.seriesName().isBlank() && b.seriesNumber() != null) {
                bySeries.computeIfAbsent(seriesKey(b.seriesName(), b.seriesNumber()), k -> new ArrayList<>()).add(b);
            }
        }
    }

    /** Ownership for each catalogue book (by catalogue id); books we don't have are absent. */
    public Map<String, Owned> match(Collection<Catalog.Book> catalogBooks) {
        Map<String, Set<LocalBook>> found = new LinkedHashMap<>();
        Set<Long> matchedByTitle = new HashSet<>();
        for (Catalog.Book cb : catalogBooks) {
            Set<LocalBook> hits = new LinkedHashSet<>(byHardcoverId.getOrDefault(cb.id(), List.of()));
            for (String isbn : normIsbns(cb.isbns())) {
                hits.addAll(byIsbn.getOrDefault(isbn, List.of()));
            }
            List<String> authors = authorNames(cb);
            for (String key : EditionMatcher.titleKeys(candidate(cb.title()))) {
                for (LocalBook lb : byTitle.getOrDefault(key, List.of())) {
                    if (EditionMatcher.authorsOverlap(authors, lb.authors())) {
                        hits.add(lb);
                        matchedByTitle.add(lb.id());
                    }
                }
            }
            if (!hits.isEmpty()) {
                found.put(cb.id(), hits);
            }
        }
        for (Catalog.Book cb : catalogBooks) {
            if (found.containsKey(cb.id())) {
                continue;
            }
            Set<LocalBook> hits = new LinkedHashSet<>();
            for (Catalog.SeriesRef s : cb.series()) {
                if (s.position() == null || s.name() == null) {
                    continue;
                }
                for (LocalBook lb : bySeries.getOrDefault(seriesKey(s.name(), s.position()), List.of())) {
                    if (!matchedByTitle.contains(lb.id()) && EditionMatcher.authorsOverlap(authorNames(cb), lb.authors())) {
                        hits.add(lb);
                    }
                }
            }
            if (!hits.isEmpty()) {
                found.put(cb.id(), hits);
            }
        }
        Map<String, Owned> out = new LinkedHashMap<>();
        found.forEach((id, locals) -> out.put(id, new Owned(
                locals.stream().map(LocalBook::id).sorted().toList(),
                locals.stream().flatMap(l -> l.formats().stream()).collect(TreeSet::new, TreeSet::add, TreeSet::addAll))));
        return out;
    }

    private static List<String> authorNames(Catalog.Book b) {
        return b.authors().stream().map(Catalog.AuthorRef::name).toList();
    }

    private static EditionCandidate candidate(String title) {
        return new EditionCandidate(0, title, List.of(), null, null, Set.of(), null, false, false);
    }

    private static String seriesKey(String name, Float number) {
        return EditionMatcher.normalize(name) + "#" + number;
    }

    private static Set<String> normIsbns(Collection<String> isbns) {
        if (isbns == null) {
            return Set.of();
        }
        Set<String> out = new HashSet<>();
        for (String s : isbns) {
            if (s == null) {
                continue;
            }
            String n = s.replaceAll("[^0-9Xx]", "").toUpperCase(Locale.ROOT);
            if (n.length() == 13) {
                out.add(n);
            } else if (n.length() == 10) {
                out.add(n);
                out.add(isbn10to13(n));
            }
        }
        return out;
    }

    /** So an ISBN-10 on one side matches the ISBN-13 on the other. */
    static String isbn10to13(String isbn10) {
        String core = "978" + isbn10.substring(0, 9);
        int sum = 0;
        for (int i = 0; i < 12; i++) {
            sum += (core.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        }
        return core + ((10 - sum % 10) % 10);
    }
}
