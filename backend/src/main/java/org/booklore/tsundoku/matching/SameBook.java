package org.booklore.tsundoku.matching;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Tsundoku (hl-67n.27): one answer to "do these two titles name the same book?" for every place
 * that asks. The title check (MatchCheck) already forgives typos, "Twelve" for "12", word order,
 * subtitles and edition words; ownership only compared exact title keys, so it missed books the
 * title check accepts. Callers keep their own other evidence and thresholds.
 */
public final class SameBook {

    private SameBook() {
    }

    /**
     * Our title and theirs name the same book: {@link MatchCheck#sameMainTitle}, the strict,
     * two-way form of the title check's rules. An unknown title proves nothing, and a summary or
     * study guide of our book is not our book.
     */
    public static boolean sameTitle(String ours, String theirs, String theirSubtitle) {
        if (ours == null || ours.isBlank() || theirs == null || theirs.isBlank()) {
            return false;
        }
        return MatchCheck.sameMainTitle(ours, theirs) && !MatchCheck.isCompanionTo(ours, theirs, theirSubtitle);
    }

    /**
     * ISBNs as digits, with each ISBN-10 also given as its ISBN-13, so an ISBN-10 on one side
     * matches the ISBN-13 on the other. Anything that is neither length is dropped.
     */
    public static Set<String> isbns(Collection<String> isbns) {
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
    public static String isbn10to13(String isbn10) {
        String core = "978" + isbn10.substring(0, 9);
        int sum = 0;
        for (int i = 0; i < 12; i++) {
            sum += (core.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        }
        return core + ((10 - sum % 10) % 10);
    }

    /** Surnames as the title check reads them ("Pratchett, Terry" and "Terry Pratchett" give "pratchett"). */
    public static Set<String> surnames(Collection<String> names) {
        return MatchCheck.surnames(names);
    }
}
