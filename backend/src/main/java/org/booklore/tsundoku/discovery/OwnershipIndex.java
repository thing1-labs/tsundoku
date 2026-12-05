package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.ComicVineMapper;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.booklore.tsundoku.editions.EditionCandidate;
import org.booklore.tsundoku.editions.EditionMatcher;
import org.booklore.tsundoku.matching.SameBook;

import java.util.*;

/**
 * Answers "do we already have this catalogue book?" for a set of library books.
 *
 * <p>Evidence, strongest first: the same Hardcover book id; a shared ISBN; the same main title
 * by an overlapping author; and, only for library books no title matched, the same series
 * number by an overlapping author. Series numbers come last because library metadata gets them
 * wrong more often than titles (a #7 tagged as #1 would otherwise "own" book 1).
 *
 * <p>With {@code lenientTitles} (hl-67n.27), a catalogue book still unmatched after that is
 * compared with the library books of an overlapping author by the shared title rule
 * ({@link SameBook#sameTitle}): typos, number words, subtitles. LocalLibrary turns it on (Jarod
 * reviewed the changed answers, 12-03); the one-argument constructor keeps it off for tests.
 */
public final class OwnershipIndex {

    /** The library books that are this catalogue book, and which formats we have of it. */
    public record Owned(List<Long> bookIds, Set<String> formats) {
    }

    private final Map<String, List<LocalBook>> byHardcoverId = new HashMap<>();
    private final Map<String, List<LocalBook>> byIsbn = new HashMap<>();
    private final Map<String, List<LocalBook>> byAsin = new HashMap<>();
    private final Map<String, List<LocalBook>> byTitle = new HashMap<>();
    private final Map<String, List<LocalBook>> bySeries = new HashMap<>();
    private final Map<String, List<LocalBook>> bySurname = new HashMap<>();
    private final boolean lenientTitles;

    public OwnershipIndex(Collection<LocalBook> books) {
        this(books, false);
    }

    public OwnershipIndex(Collection<LocalBook> books, boolean lenientTitles) {
        this.lenientTitles = lenientTitles;
        for (LocalBook b : books) {
            for (String surname : SameBook.surnames(b.authors())) {
                bySurname.computeIfAbsent(surname, k -> new ArrayList<>()).add(b);
            }
            if (b.hardcoverBookId() != null && !b.hardcoverBookId().isBlank()) {
                byHardcoverId.computeIfAbsent(HardcoverMapper.id(b.hardcoverBookId().trim()), k -> new ArrayList<>()).add(b);
            }
            for (String isbn : SameBook.isbns(b.isbns())) {
                byIsbn.computeIfAbsent(isbn, k -> new ArrayList<>()).add(b);
            }
            if (b.asin() != null && !b.asin().isBlank()) {
                byAsin.computeIfAbsent(b.asin().trim().toUpperCase(Locale.ROOT), k -> new ArrayList<>()).add(b);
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
            for (String isbn : SameBook.isbns(cb.isbns())) {
                hits.addAll(byIsbn.getOrDefault(isbn, List.of()));
            }
            for (String asin : cb.asins()) {
                hits.addAll(byAsin.getOrDefault(asin.trim().toUpperCase(Locale.ROOT), List.of()));
            }
            List<String> authors = authorNames(cb);
            // Tsundoku: an edition's own title counts too: 'Sorcerer's Stone' is 'Philosopher's Stone' (hl-67n.39)
            List<String> titles = new ArrayList<>();
            titles.add(cb.title());
            titles.addAll(cb.editionTitles());
            for (String title : titles) {
                for (String key : EditionMatcher.titleKeys(candidate(title))) {
                    for (LocalBook lb : byTitle.getOrDefault(key, List.of())) {
                        if (EditionMatcher.authorsOverlap(authors, lb.authors())) {
                            hits.add(lb);
                            matchedByTitle.add(lb.id());
                        }
                    }
                }
            }
            if (hits.isEmpty() && lenientTitles) {
                for (LocalBook lb : sameTitleByAuthor(cb, authors)) {
                    hits.add(lb);
                    matchedByTitle.add(lb.id());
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
                    // a ComicVine issue has no authors: its series name and number are all there is (hl-67n.60)
                    boolean authorsFit = ComicVineMapper.isComicVine(cb.id()) || EditionMatcher.authorsOverlap(authorNames(cb), lb.authors());
                    if (!matchedByTitle.contains(lb.id()) && authorsFit) {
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

    /** Library books by one of the catalogue book's authors whose title names it (hl-67n.27). */
    private Set<LocalBook> sameTitleByAuthor(Catalog.Book cb, List<String> authors) {
        Set<LocalBook> out = new LinkedHashSet<>();
        for (String surname : SameBook.surnames(authors)) {
            for (LocalBook lb : bySurname.getOrDefault(surname, List.of())) {
                if (!EditionMatcher.authorsOverlap(authors, lb.authors())) {
                    continue;
                }
                boolean same = SameBook.sameTitle(lb.title(), cb.title(), cb.subtitle())
                        || cb.editionTitles().stream().anyMatch(t -> SameBook.sameTitle(lb.title(), t, null));
                if (same) {
                    out.add(lb);
                }
            }
        }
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
}
