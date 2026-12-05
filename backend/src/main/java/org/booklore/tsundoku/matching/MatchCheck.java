package org.booklore.tsundoku.matching;

import org.apache.commons.text.similarity.LevenshteinDistance;
import org.booklore.tsundoku.editions.EditionMatcher;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Is a provider's book plausibly ours? Used to throw out matches that came from a wrong
 * identifier, e.g. an EPUB whose embedded ISBN belongs to another book in the series
 * ("This Inevitable Ruin" carrying the ISBN of "Dungeon Crawler Carl").
 *
 * <p>Lenient about how a title is written (typos, "Psycho Shop"/"Psychoshop", "Twelve"/"12",
 * word order, subtitles, an author's name in front), strict about what it is: our main title must
 * show up in theirs, and two different volume numbers never agree. A provider title that is only
 * the series name inside our title ("Dungeon Crawler Carl" for "This Inevitable Ruin: Dungeon
 * Crawler Carl Book 7") does not agree. Nor, the other way round, does our title when theirs uses
 * it as a series name: "Dungeon Crawler Carl" is book 1, not "This Inevitable Ruin: Dungeon
 * Crawler Carl Book 7" or "... A Dungeon Crawler Carl Novel" (Jarod, hl-67n.24, 11-18). Looser
 * cases are left unmatched for Review Matches (hl-67n.22) rather than guessed.
 */
public final class MatchCheck {

    private static final Pattern BRACKETS = Pattern.compile("[(\\[{][^)\\]}]*[)\\]}]");
    private static final Pattern SEPARATOR = Pattern.compile("\\s*(:|\\s[-–—]\\s|,\\s+or\\s)\\s*");
    private static final Pattern SERIES_MARKER = Pattern.compile(".*\\b(book|vol|volume|part|no)\\s*\\d+(\\.\\d+)?$");
    private static final Set<String> NUMBER_MARKERS = Set.of("book", "vol", "volume", "part", "no", "number");
    private static final Map<String, String> NUMBER_WORDS = Map.ofEntries(
            Map.entry("one", "1"), Map.entry("two", "2"), Map.entry("three", "3"), Map.entry("four", "4"),
            Map.entry("five", "5"), Map.entry("six", "6"), Map.entry("seven", "7"), Map.entry("eight", "8"),
            Map.entry("nine", "9"), Map.entry("ten", "10"), Map.entry("eleven", "11"), Map.entry("twelve", "12"),
            Map.entry("thirteen", "13"), Map.entry("fourteen", "14"), Map.entry("fifteen", "15"),
            Map.entry("sixteen", "16"), Map.entry("seventeen", "17"), Map.entry("eighteen", "18"),
            Map.entry("nineteen", "19"), Map.entry("twenty", "20"));
    /** Words that say nothing about which book it is. */
    private static final Set<String> FILLER = Set.of("a", "an", "the", "and", "or", "of", "in", "on", "at", "to", "for", "with", "by", "s");
    /** Words that only describe an edition: "Dune Deluxe Edition" is still "Dune". */
    private static final Set<String> EDITION_WORDS = Set.of("deluxe", "edition", "anniversary", "illustrated", "unabridged",
            "abridged", "complete", "novel", "special", "collector", "collectors", "revised", "expanded", "annotated",
            "ebook", "kindle", "digital", "definitive", "uncut", "remastered", "updated", "enlarged", "enhanced",
            "international", "restored", "version", "second", "third", "2nd", "3rd");
    /** Words that, right after a name, make it a series name: "A Dungeon Crawler Carl Novel". */
    private static final Set<String> SERIES_WORDS = Set.of("novel", "novella", "series", "saga", "trilogy", "cycle",
            "sequence", "chronicles", "book", "volume", "vol");
    private static final double ENOUGH = 0.8;

    private MatchCheck() {
    }

    /** True when either title is unknown, or they name the same book. */
    public static boolean titlesAgree(String ours, String theirs, String theirSubtitle) {
        Title a = Title.of(ours, null);
        Title b = Title.of(theirs, theirSubtitle);
        if (a.full.isEmpty() || b.full.isEmpty()) {
            return true;
        }
        Set<String> numsA = numbers(a.full);
        Set<String> numsB = numbers(b.full);
        if (!numsA.isEmpty() && !numsB.isEmpty() && numsA.stream().noneMatch(numsB::contains)) {
            return false; // "Volume Two" is never "Vol. 1"
        }
        if (compact(a.main).equals(compact(b.main)) || compact(a.full).equals(compact(b.full))) {
            return true;
        }
        // the same main title, whatever the word order or spelling slips
        if (coverage(a.main, b.main) >= ENOUGH && coverage(b.main, a.main) >= ENOUGH) {
            return true;
        }
        // below, our title only has to appear inside theirs, so first rule out theirs naming it as its series
        if (numsA.isEmpty() && namedAsSeries(a.main, b.full)) {
            return false;
        }
        // our main title inside their title + subtitle ("Guards! Guards!" in "Discworld: Guards! Guards!")
        if (a.main.size() >= 2 && coverage(a.main, b.full) >= ENOUGH) {
            return true;
        }
        // our whole title inside theirs ("Opus: The Complete Library" in "Berkeley Breathed's Opus: The Complete Library ...")
        if (a.full.size() >= 2 && coverage(a.full, b.full) >= ENOUGH) {
            return true;
        }
        // ours is theirs plus edition words ("Dune Deluxe Edition" is "Dune"; "Dune Messiah" is not)
        return startsWith(a.main, b.main)
                && a.main.subList(b.main.size(), a.main.size()).stream().allMatch(w -> EDITION_WORDS.contains(w) || isNumber(w));
    }

    /**
     * Phrases that make a book one about another book: "SUMMARY OF CRITICAL MASS - A Guide To Daniel
     * Suarez's Book" is not "Critical Mass", although our title appears in it (hl-67n.33).
     */
    private static final List<String> COMPANION_PHRASES = List.of("summary", "summaries", "study guide", "analysis of",
            "workbook", "guide to", "key takeaways", "conversation starters", "trivia", "quiz", "sparknotes",
            "cliffsnotes", "notes on", "readers guide", "reader s guide", "book review", "unofficial companion");
    /** Words after a surname that are not the surname: "Martin Luther King Jr." */
    private static final Set<String> NAME_SUFFIXES = Set.of("jr", "sr", "ii", "iii", "iv", "phd", "md");
    /** Author names that say nothing. */
    private static final Set<String> UNKNOWN_AUTHORS = Set.of("unknown", "unknown author", "various", "various authors", "anonymous");

    /**
     * Positive evidence, unlike {@link #titlesAgree} (a veto that lets "B.P.R.D." through for every
     * B.P.R.D. volume): the main titles have the same words, with spelling slips forgiven and
     * edition words ignored, and the volume numbers are the same on both sides, none included.
     * "The Sandman Vol. 1" is not "The Sandman #37"; "Fire & Blood" is not "Fire & Blood, Part II"
     * (hl-67n.27, from the before/after list over the dev library).
     */
    static boolean sameMainTitle(String ours, String theirs) {
        Title a = Title.of(ours, null);
        Title b = Title.of(theirs, null);
        List<String> am = withoutTrailingEditionWords(a.main);
        List<String> bm = withoutTrailingEditionWords(b.main);
        if (am.isEmpty() || bm.isEmpty() || !numbers(a.full).equals(numbers(b.full))) {
            return false;
        }
        // every word on each side, not 80 %: "Hellboy and the B.P.R.D." (b p r d) would otherwise
        // be "Hellboy & B.P.R.D. Omnibus"
        return compact(am).equals(compact(bm)) || (am.size() == bm.size() && coverage(am, bm) == 1.0 && coverage(bm, am) == 1.0);
    }

    /** "Dune Deluxe Edition" is Dune; "Sandman Special 1" and "Annotated Sandman" are other books. */
    private static List<String> withoutTrailingEditionWords(List<String> words) {
        int end = words.size();
        while (end > 0 && EDITION_WORDS.contains(words.get(end - 1))) {
            end--;
        }
        return words.subList(0, end);
    }

    /**
     * True when theirs is a book about ours (a summary, study guide, workbook...) and ours isn't
     * itself one: such a phrase appears in their title or subtitle but not in our title.
     */
    public static boolean isCompanionTo(String ours, String theirs, String theirSubtitle) {
        String their = " " + EditionMatcher.normalize((theirs == null ? "" : theirs) + " " + (theirSubtitle == null ? "" : theirSubtitle)) + " ";
        String our = " " + EditionMatcher.normalize(ours) + " ";
        for (String phrase : COMPANION_PHRASES) {
            String p = " " + phrase + " ";
            if (their.contains(p) && !our.contains(p)) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when either side has no usable author, or the two share a surname (with the same
     * tolerance for typos as titles). "Pratchett, Terry" and "Terry Pratchett" agree.
     */
    public static boolean authorsAgree(Collection<String> ours, Collection<String> theirs) {
        Set<String> a = surnames(ours);
        Set<String> b = surnames(theirs);
        if (a.isEmpty() || b.isEmpty()) {
            return true;
        }
        return a.stream().anyMatch(x -> b.stream().anyMatch(y -> sameWord(x, y)));
    }

    static Set<String> surnames(Collection<String> names) {
        Set<String> out = new LinkedHashSet<>();
        if (names == null) {
            return out;
        }
        for (String name : names) {
            if (name == null || UNKNOWN_AUTHORS.contains(EditionMatcher.normalize(name))) {
                continue;
            }
            String bare = BRACKETS.matcher(name).replaceAll(" ").trim(); // "Lionel Giles (translator)"
            String surnamePart = bare.contains(",") ? bare.substring(0, bare.indexOf(',')) : bare;
            List<String> words = new ArrayList<>(List.of(EditionMatcher.normalize(surnamePart).split(" ")));
            words.removeIf(w -> w.isBlank() || NAME_SUFFIXES.contains(w));
            if (!words.isEmpty()) {
                out.add(bare.contains(",") ? String.join(" ", words) : words.getLast());
            }
        }
        return out;
    }

    /** A title as words: the main title (before any subtitle, after any "Series, Book 2 -" lead-in) and all of it. */
    private record Title(List<String> main, List<String> full) {

        static Title of(String title, String subtitle) {
            if (title == null || title.isBlank()) {
                return new Title(List.of(), List.of());
            }
            String text = BRACKETS.matcher(title).replaceAll(" ").trim();
            String[] parts = SEPARATOR.split(text, 2);
            String main = parts[0];
            if (parts.length == 2 && SERIES_MARKER.matcher(EditionMatcher.normalize(parts[0])).matches()) {
                String tail = SEPARATOR.split(parts[1], 2)[0];
                if (!EditionMatcher.normalize(tail).isEmpty()) {
                    main = tail;
                }
            }
            String all = subtitle == null || subtitle.isBlank() ? text : text + " " + BRACKETS.matcher(subtitle).replaceAll(" ");
            List<String> mainWords = words(main);
            List<String> fullWords = words(all);
            return new Title(mainWords.isEmpty() ? fullWords : mainWords, fullWords);
        }
    }

    /** Normalised words; number words become digits and "book 7"/"vol. 3" become just the number. */
    static List<String> words(String s) {
        String n = EditionMatcher.normalize(s);
        if (n.isEmpty()) {
            return List.of();
        }
        String[] raw = n.split(" ");
        List<String> out = new ArrayList<>(raw.length);
        for (int i = 0; i < raw.length; i++) {
            String w = NUMBER_WORDS.getOrDefault(raw[i], raw[i]);
            boolean beforeNumber = i + 1 < raw.length && isNumber(NUMBER_WORDS.getOrDefault(raw[i + 1], raw[i + 1]));
            if (NUMBER_MARKERS.contains(w) && beforeNumber) {
                continue;
            }
            out.add(w);
        }
        List<String> telling = out.stream().filter(w -> !FILLER.contains(w)).toList();
        return telling.isEmpty() ? out : telling;
    }

    /**
     * True when {@code ours} appears in {@code theirs} followed by a volume number other than 1
     * ("dungeon crawler carl 7"; words() has already dropped "Book") or by a series word
     * ("dungeon crawler carl novel").
     */
    static boolean namedAsSeries(List<String> ours, List<String> theirs) {
        if (ours.isEmpty()) {
            return false;
        }
        for (int i = 0; i + ours.size() < theirs.size(); i++) {
            if (!startsWith(theirs.subList(i, theirs.size()), ours)) {
                continue;
            }
            String next = theirs.get(i + ours.size());
            if (SERIES_WORDS.contains(next) || (isNumber(next) && next.length() <= 3 && !next.equals("1"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNumber(String w) {
        return !w.isEmpty() && w.chars().allMatch(Character::isDigit);
    }

    /** Volume-style numbers (up to three digits; years and the like don't count). */
    private static Set<String> numbers(List<String> words) {
        Set<String> out = new HashSet<>();
        for (String w : words) {
            if (isNumber(w) && w.length() <= 3) {
                out.add(w);
            }
        }
        return out;
    }

    private static String compact(List<String> words) {
        return String.join("", words);
    }

    /** Share of {@code of}'s words found in {@code in}, allowing a typo in longer words. */
    private static double coverage(List<String> of, List<String> in) {
        if (of.isEmpty()) {
            return 0;
        }
        int found = 0;
        for (String w : of) {
            if (in.stream().anyMatch(x -> sameWord(w, x))) {
                found++;
            }
        }
        return (double) found / of.size();
    }

    private static boolean sameWord(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        int shorter = Math.min(a.length(), b.length());
        if (shorter < 5 || isNumber(a) || isNumber(b)) {
            return false;
        }
        return LevenshteinDistance.getDefaultInstance().apply(a, b) <= (shorter >= 9 ? 2 : 1);
    }

    private static boolean startsWith(List<String> longer, List<String> start) {
        if (start.isEmpty() || longer.size() < start.size()) {
            return false;
        }
        for (int i = 0; i < start.size(); i++) {
            if (!sameWord(longer.get(i), start.get(i))) {
                return false;
            }
        }
        return true;
    }
}
