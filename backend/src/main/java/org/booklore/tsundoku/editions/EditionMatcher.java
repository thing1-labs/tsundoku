package org.booklore.tsundoku.editions;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds audiobooks and ebooks in one library that are editions of the same work.
 * <p>
 * Only books that hold a single kind of edition are considered: audiobook-only books are matched
 * against ebook-only books. Books already holding both are done.
 * <p>
 * Confidence:
 * <ul>
 *   <li><b>HIGH</b>: same Hardcover book, a shared ISBN, or the same full title and a shared author</li>
 *   <li><b>MEDIUM</b>: same main title (subtitle ignored) and a shared author, or the same series and
 *       number plus a shared author and related titles</li>
 * </ul>
 * Different Hardcover books are never suggested. Different numbers in the same series only pass on a
 * matching title and author, as MEDIUM with a "check the metadata" note: in real libraries the
 * series number is wrong more often than the title.
 */
public final class EditionMatcher {

    private static final Pattern BRACKETS = Pattern.compile("[(\\[{][^)\\]}]*[)\\]}]");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern LEADING_ARTICLE = Pattern.compile("^(the|a|an) ");
    private static final Pattern SUBTITLE_SPLIT = Pattern.compile("\\s*(:|\\s[-–—]\\s).*$");
    private static final Pattern FIRST_SEPARATOR = Pattern.compile("\\s*(:|\\s[-–—]\\s)\\s*");
    /** A title head that is only a series marker, e.g. "Dungeon Crawler Carl, Book 2". */
    private static final Pattern SERIES_MARKER = Pattern.compile(".*\\b(book|vol|volume|part|no)\\s*\\d+(\\.\\d+)?$");

    private EditionMatcher() {
    }

    public static List<EditionMatch> match(Collection<EditionCandidate> books, Set<Set<Long>> dismissedPairs) {
        List<EditionCandidate> audio = books.stream().filter(b -> b.hasAudio() && !b.hasText()).toList();
        List<EditionCandidate> text = books.stream().filter(b -> b.hasText() && !b.hasAudio()).toList();

        // Index ebooks by their main title so we don't compare every pair.
        Map<String, List<EditionCandidate>> textByCoreTitle = new HashMap<>();
        Map<String, List<EditionCandidate>> textBySeriesKey = new HashMap<>();
        Map<String, List<EditionCandidate>> textByHardcover = new HashMap<>();
        Map<String, List<EditionCandidate>> textByIsbn = new HashMap<>();
        for (EditionCandidate t : text) {
            for (String key : titleKeys(t)) {
                textByCoreTitle.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
            }
            seriesKey(t).ifPresent(k -> textBySeriesKey.computeIfAbsent(k, x -> new ArrayList<>()).add(t));
            if (notBlank(t.hardcoverBookId())) {
                textByHardcover.computeIfAbsent(t.hardcoverBookId().trim(), k -> new ArrayList<>()).add(t);
            }
            for (String isbn : normIsbns(t.isbns())) {
                textByIsbn.computeIfAbsent(isbn, k -> new ArrayList<>()).add(t);
            }
        }

        List<EditionMatch> raw = new ArrayList<>();
        for (EditionCandidate a : audio) {
            Set<EditionCandidate> pool = new LinkedHashSet<>();
            for (String key : titleKeys(a)) {
                pool.addAll(textByCoreTitle.getOrDefault(key, List.of()));
            }
            seriesKey(a).ifPresent(k -> pool.addAll(textBySeriesKey.getOrDefault(k, List.of())));
            if (notBlank(a.hardcoverBookId())) {
                pool.addAll(textByHardcover.getOrDefault(a.hardcoverBookId().trim(), List.of()));
            }
            for (String isbn : normIsbns(a.isbns())) {
                pool.addAll(textByIsbn.getOrDefault(isbn, List.of()));
            }

            List<EditionMatch> forThisAudiobook = new ArrayList<>();
            for (EditionCandidate t : pool) {
                if (dismissedPairs.contains(Set.of(a.id(), t.id()))) {
                    continue;
                }
                score(a, t).ifPresent(forThisAudiobook::add);
            }
            // Keep only the best confidence level for this audiobook.
            forThisAudiobook.stream().map(EditionMatch::confidence).min(Comparator.naturalOrder())
                    .ifPresent(best -> forThisAudiobook.stream().filter(m -> m.confidence() == best).forEach(raw::add));
        }

        // A pair is ambiguous when either side appears in more than one suggestion.
        Map<Long, Long> audioCounts = raw.stream().collect(Collectors.groupingBy(EditionMatch::audiobookBookId, Collectors.counting()));
        Map<Long, Long> textCounts = raw.stream().collect(Collectors.groupingBy(EditionMatch::ebookBookId, Collectors.counting()));
        return raw.stream()
                .map(m -> new EditionMatch(m.audiobookBookId(), m.ebookBookId(), m.confidence(), m.reasons(),
                        audioCounts.get(m.audiobookBookId()) > 1 || textCounts.get(m.ebookBookId()) > 1))
                .sorted(Comparator.comparing(EditionMatch::confidence)
                        .thenComparing(EditionMatch::ambiguous)
                        .thenComparing(EditionMatch::audiobookBookId))
                .toList();
    }

    /** Scores one audiobook/ebook pair, or empty when they shouldn't be suggested. */
    static Optional<EditionMatch> score(EditionCandidate a, EditionCandidate t) {
        boolean bothHardcover = notBlank(a.hardcoverBookId()) && notBlank(t.hardcoverBookId());
        if (bothHardcover && !a.hardcoverBookId().trim().equals(t.hardcoverBookId().trim())) {
            return Optional.empty();
        }

        boolean authorOverlap = authorsOverlap(a.authors(), t.authors());
        Set<String> sharedIsbns = new HashSet<>(normIsbns(a.isbns()));
        sharedIsbns.retainAll(normIsbns(t.isbns()));

        String fullA = fullTitle(a.title());
        boolean sameFullTitle = !fullA.isEmpty() && fullA.equals(fullTitle(t.title()));
        Set<String> sharedKeys = new HashSet<>(titleKeys(a));
        sharedKeys.retainAll(titleKeys(t));
        boolean sameCoreTitle = !sharedKeys.isEmpty();
        String coreA = coreTitle(a.title());
        String coreT = coreTitle(t.title());
        boolean relatedTitles = sameCoreTitle || (!coreA.isEmpty() && !coreT.isEmpty() && (coreA.contains(coreT) || coreT.contains(coreA)));

        boolean sameSeries = notBlank(a.seriesName()) && notBlank(t.seriesName())
                && normalize(a.seriesName()).equals(normalize(t.seriesName()));
        boolean numberConflict = sameSeries && a.seriesNumber() != null && t.seriesNumber() != null
                && !a.seriesNumber().equals(t.seriesNumber());
        boolean sameSeriesEntry = sameSeries && !numberConflict && a.seriesNumber() != null && t.seriesNumber() != null;

        List<String> reasons = new ArrayList<>();
        if (bothHardcover) {
            reasons.add("Same Hardcover book");
        }
        if (!sharedIsbns.isEmpty()) {
            reasons.add("Same ISBN");
        }
        if (sameFullTitle && authorOverlap) {
            reasons.add("Same title and author");
        } else if (sameCoreTitle && authorOverlap) {
            reasons.add("Same title (ignoring subtitle) and author");
        }
        if (sameSeriesEntry && authorOverlap) {
            reasons.add("Same series and number, same author");
        }

        boolean strongId = bothHardcover || !sharedIsbns.isEmpty();
        if (numberConflict) {
            // A title that is just the series name ("Dungeon Crawler Carl: ...") says nothing about which book.
            boolean titleIsSeries = sharedKeys.stream().allMatch(k -> k.equals(normalize(a.seriesName())));
            if (!strongId && !(sameCoreTitle && authorOverlap && !titleIsSeries)) {
                return Optional.empty();
            }
            reasons.add("Series numbers differ (#" + fmt(a.seriesNumber()) + " vs #" + fmt(t.seriesNumber()) + "): check the metadata");
            return Optional.of(new EditionMatch(a.id(), t.id(), EditionMatch.Confidence.MEDIUM, List.copyOf(reasons), false));
        }

        boolean high = strongId || (sameFullTitle && authorOverlap);
        boolean medium = authorOverlap && (sameCoreTitle || (sameSeriesEntry && relatedTitles));
        if (!high && !medium) {
            return Optional.empty();
        }
        return Optional.of(new EditionMatch(a.id(), t.id(),
                high ? EditionMatch.Confidence.HIGH : EditionMatch.Confidence.MEDIUM, List.copyOf(reasons), false));
    }

    private static String fmt(Float n) {
        return n == n.intValue() ? String.valueOf(n.intValue()) : String.valueOf(n);
    }

    // ---- normalisation -------------------------------------------------------------------------

    public static String normalize(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFKD);
        n = MARKS.matcher(n).replaceAll("");
        n = n.toLowerCase(Locale.ROOT).replace("&", " and ");
        n = NON_ALNUM.matcher(n).replaceAll(" ").trim().replaceAll("\\s+", " ");
        return LEADING_ARTICLE.matcher(n).replaceFirst("");
    }

    /** Title with bracketed parts removed, e.g. "(Unabridged)" or "(Cradle Book 1)". */
    public static String fullTitle(String title) {
        return title == null ? "" : normalize(BRACKETS.matcher(title).replaceAll(" "));
    }

    /** Main title only: bracketed parts and anything after ":" or " - " removed. */
    public static String coreTitle(String title) {
        if (title == null) {
            return "";
        }
        String noBrackets = BRACKETS.matcher(title).replaceAll(" ");
        return normalize(SUBTITLE_SPLIT.matcher(noBrackets).replaceFirst(""));
    }

    /**
     * The title forms a book can be matched on: its main title and, for names like
     * "Dungeon Crawler Carl, Book 2 - Carl's Doomsday Scenario", the part after the series marker.
     */
    public static Set<String> titleKeys(EditionCandidate b) {
        Set<String> keys = new LinkedHashSet<>();
        String core = coreTitle(b.title());
        if (!core.isEmpty()) {
            keys.add(core);
        }
        if (b.title() != null) {
            String noBrackets = BRACKETS.matcher(b.title()).replaceAll(" ").trim();
            String[] parts = FIRST_SEPARATOR.split(noBrackets, 2);
            if (parts.length == 2) {
                String head = normalize(parts[0]);
                String tail = coreTitle(parts[1]);
                if (SERIES_MARKER.matcher(head).matches() && !tail.isEmpty()) {
                    keys.add(tail);
                }
            }
        }
        return keys;
    }

    static Optional<String> seriesKey(EditionCandidate b) {
        if (!notBlank(b.seriesName()) || b.seriesNumber() == null) {
            return Optional.empty();
        }
        return Optional.of(normalize(b.seriesName()) + "#" + b.seriesNumber());
    }

    public static boolean authorsOverlap(List<String> a, List<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return false;
        }
        Set<String> fullA = a.stream().map(EditionMatcher::normalize).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        Set<String> fullB = b.stream().map(EditionMatcher::normalize).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        if (!Collections.disjoint(fullA, fullB)) {
            return true;
        }
        // "Neil Gaiman" vs "Gaiman, Neil" or "N. Gaiman": compare surnames.
        return !Collections.disjoint(surnames(a), surnames(b));
    }

    private static Set<String> surnames(List<String> names) {
        Set<String> out = new HashSet<>();
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            String n = name.trim();
            String surname = n.contains(",") ? n.substring(0, n.indexOf(',')) : n.substring(n.lastIndexOf(' ') + 1);
            String norm = normalize(surname);
            if (norm.length() > 1) {
                out.add(norm);
            }
        }
        return out;
    }

    private static Set<String> normIsbns(Set<String> isbns) {
        if (isbns == null) {
            return Set.of();
        }
        return isbns.stream().filter(Objects::nonNull)
                .map(s -> s.replaceAll("[^0-9Xx]", "").toUpperCase(Locale.ROOT))
                .filter(s -> s.length() == 10 || s.length() == 13)
                .collect(Collectors.toSet());
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
