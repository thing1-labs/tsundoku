package org.booklore.tsundoku.matching;

import org.booklore.model.dto.BookMetadata;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tsundoku: a series written into a title, taken out of the title and into the series fields (hl-67n.33).
 *
 * <p>Kindle and Amazon titles end in the series ("Leviathan Wakes (The Expanse Book 1)"), Audible and
 * some publishers put it after a colon ("This Inevitable Ruin: Dungeon Crawler Carl Book 7",
 * "The Dungeon Anarchist's Cookbook: Dungeon Crawler Carl, Book III") or before the title
 * ("Dungeon Crawler Carl, Book 3 - The Dungeon Anarchist's Cookbook"). On Jarod's dev library about
 * 50 books looked like this, nearly all with no series set.
 *
 * <p>Left alone on purpose: comic issues ("Adventure Time #12"), titles that only end in a volume
 * ("Weird Heroes, Volume 1"), box sets and ranges ("(Books 1-3 Box Set)"), and numbers that belong
 * to the title ("Fahrenheit 451: A Novel").
 */
public final class SeriesInTitle {

    /** What a title says: the title without the series, the series, and its number (null when none). */
    public record Parsed(String title, String series, Float number) {
    }

    private static final String NUM = "(\\d+(?:\\.\\d+)?)";
    private static final String NUM_OR_ROMAN = "(\\d+(?:\\.\\d+)?|[ivxlcdm]+)";
    private static final String BOOK_WORD = "(?:book|bk\\.?|vol\\.?|volume|part|no\\.?|#)";

    /** "Title (Series Book 2)", "Title (Series, Book 2)", "Title (Series, #9)". */
    private static final Pattern TRAILING_PARENS = Pattern.compile(
            "^(.+?)\\s*[(\\[]\\s*([^()\\[\\]]+?)\\s*(?:,\\s*|:\\s*|\\s+)" + BOOK_WORD + "\\s*" + NUM_OR_ROMAN + "\\s*[)\\]]\\s*$",
            Pattern.CASE_INSENSITIVE);
    /** "Title: Series, Book 2" or "Title - Series Book III"; the series is after the last separator. */
    private static final Pattern TITLE_THEN_SERIES = Pattern.compile(
            "^(.+)\\s*(?::|\\s[-–—]\\s)\\s*([^:]+?),?\\s+" + BOOK_WORD + "\\s*" + NUM_OR_ROMAN + "\\s*$",
            Pattern.CASE_INSENSITIVE);
    /**
     * "Series, Book 3 - Title", "Series #3: Title" or "Series 6 - Title" (the sort-album form). A bare
     * number needs " - " (a colon after a number is usually the title: "2001: A Space Odyssey") and is
     * never roman ("Henry V - A Play").
     */
    private static final Pattern SERIES_THEN_TITLE = Pattern.compile(
            "^(.+?)(?:,\\s*(?:" + BOOK_WORD + "\\s*)?|\\s+" + BOOK_WORD + "\\s*)" + NUM_OR_ROMAN + "\\s*(?::|\\s[-–—]\\s)\\s*(.+)$"
                    + "|^(.+?)\\s+" + NUM + "\\s+[-–—]\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    /** "Hellboy Vol. 5: Conqueror Worm": how comics are named, always kept as it is. */
    private static final Pattern VOLUME_TITLE = Pattern.compile(
            "^(.+?),?\\s+(?:vol\\.?|volume)\\s*" + NUM_OR_ROMAN + "\\s*(?::|\\s[-–—]\\s)\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    /** Words that make a bracket a box set or a collection, not one book of a series. */
    private static final Pattern NOT_ONE_BOOK = Pattern.compile(
            "\\b(books|box(ed)?\\s*set|contains|collection|omnibus|bundle)\\b|\\d\\s*[-–]\\s*\\d", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROMAN = Pattern.compile("^(?=[ivxlcdm])m{0,3}(cm|cd|d?c{0,3})(xc|xl|l?x{0,3})(ix|iv|v?i{0,3})$", Pattern.CASE_INSENSITIVE);
    /** "A Seventeen Series Novel": the article goes only in this form ("A Song of Ice and Fire" keeps it). */
    private static final Pattern A_SERIES_NOVEL = Pattern.compile("^an?\\s+(.+?)(?:\\s+series)?\\s+novels?$", Pattern.CASE_INSENSITIVE);
    /** "Takeshi Kovacs Novels", "Silo series", "Mercury Series". */
    private static final Pattern SERIES_WORDING = Pattern.compile("^(.+?)(?:\\s+novels?)?(?:\\s+series)?$", Pattern.CASE_INSENSITIVE);

    private SeriesInTitle() {
    }

    /** The series a title carries, or empty when it carries none (or only looks like it does). */
    public static Optional<Parsed> parse(String title) {
        return parse(title, List.of());
    }

    /**
     * As above, and empty when what would be left of the title is one of the book's authors:
     * "The Umbrella Academy_ Dallas #5 - Gerard Way" is a file name, not "Series #5 - Title" (dev, 11-28).
     */
    public static Optional<Parsed> parse(String title, Collection<String> authors) {
        Optional<Parsed> p = parseTitle(title);
        if (p.isPresent() && authors != null
                && authors.stream().anyMatch(a -> a != null && !key(a).isEmpty() && key(a).equals(key(p.get().title())))) {
            return Optional.empty();
        }
        return p;
    }

    private static Optional<Parsed> parseTitle(String title) {
        if (title == null || title.isBlank()) {
            return Optional.empty();
        }
        String t = title.trim();
        Matcher m = TRAILING_PARENS.matcher(t);
        if (m.matches()) {
            return build(m.group(1), m.group(2), m.group(3));
        }
        m = TITLE_THEN_SERIES.matcher(t);
        if (m.matches()) {
            return build(m.group(1), m.group(2), m.group(3));
        }
        m = SERIES_THEN_TITLE.matcher(t);
        if (m.matches()) {
            int g = m.group(1) != null ? 1 : 4; // which of the two forms matched
            return build(m.group(g + 2), m.group(g), m.group(g + 1));
        }
        return Optional.empty();
    }

    /**
     * The metadata with the series taken out of its title. The series and number are filled only when
     * the book has none; a book whose series differs from the one in its title is left as it is.
     */
    public static BookMetadata apply(BookMetadata in) {
        return apply(in, null);
    }

    /**
     * As above, and the metadata as it is when its title is only the file name and no author is
     * known: "The Umbrella Academy_ Dallas #5 - Gerard Way.cbr" ends in the author, but with no
     * author to compare it reads like "Series #5 - Title" (dev, 11-28). A metadata fetch fixes those.
     */
    public static BookMetadata apply(BookMetadata in, String fileName) {
        if (in == null) {
            return null;
        }
        if (isBareFileName(in.getTitle(), fileName, in.getAuthors())) {
            return in;
        }
        Optional<Parsed> parsed = parse(in.getTitle(), in.getAuthors());
        if (parsed.isEmpty()) {
            return in;
        }
        Parsed p = parsed.get();
        if (keepVolumeTitle(in.getTitle())) {
            return in;
        }
        boolean hasSeries = in.getSeriesName() != null && !in.getSeriesName().isBlank();
        if (hasSeries && !sameSeries(in.getSeriesName(), p.series())) {
            return in;
        }
        BookMetadata.BookMetadataBuilder out = in.toBuilder().title(p.title());
        if (!hasSeries) {
            // a number without a series is left over from somewhere else (an audiobook's track number)
            out.seriesName(p.series()).seriesNumber(p.number());
        } else if (in.getSeriesNumber() == null) {
            out.seriesNumber(p.number());
        }
        return out.build();
    }

    /**
     * True for a comic-style "Series Vol. N: Title": the volume is part of how the book is named, so
     * the title stays as it is, with or without a series on the book; a metadata fetch sets the
     * series (Jarod, 11-28: "Sandman Vol. 3: Dream Country" would otherwise keep a stray "(The Sandman)").
     */
    public static boolean keepVolumeTitle(String title) {
        return title != null && VOLUME_TITLE.matcher(title.trim()).matches();
    }

    /** True when the title is the file name without its extension and the book has no author. */
    public static boolean isBareFileName(String title, String fileName, Collection<String> authors) {
        if (title == null || fileName == null || (authors != null && authors.stream().anyMatch(a -> a != null && !a.isBlank()))) {
            return false;
        }
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        return !key(stem).isEmpty() && key(stem).equals(key(title));
    }

    /** Same series, ignoring case, punctuation, a leading "The" and a trailing "Series". */
    public static boolean sameSeries(String a, String b) {
        return a != null && b != null && key(a).equals(key(b));
    }

    private static String key(String series) {
        String k = series.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        k = k.replaceFirst("^the ", "").replaceFirst(" series$", "");
        return k;
    }

    private static Optional<Parsed> build(String title, String series, String number) {
        if (title == null || series == null) {
            return Optional.empty();
        }
        String t = title.trim();
        String s = series.trim().replaceAll("[\\s\\-–—:,;_]+$", ""); // "Valerian & Laureline - Volume 1 - ..."
        Float n = number(number);
        if (t.isEmpty() || n == null || NOT_ONE_BOOK.matcher(s).find() || s.chars().noneMatch(Character::isLetter)) {
            return Optional.empty();
        }
        Matcher a = A_SERIES_NOVEL.matcher(s);
        if (a.matches()) {
            s = a.group(1).trim();
        } else {
            Matcher w = SERIES_WORDING.matcher(s);
            if (w.matches() && !w.group(1).isBlank()) {
                s = w.group(1).trim();
            }
        }
        return Optional.of(new Parsed(t, s, n));
    }

    private static Float number(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        if (Character.isDigit(s.charAt(0))) {
            try {
                return Float.parseFloat(s);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return ROMAN.matcher(s).matches() ? (float) roman(s.toUpperCase(Locale.ROOT)) : null;
    }

    private static int roman(String s) {
        int total = 0;
        int prev = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            int v = switch (s.charAt(i)) {
                case 'I' -> 1;
                case 'V' -> 5;
                case 'X' -> 10;
                case 'L' -> 50;
                case 'C' -> 100;
                case 'D' -> 500;
                default -> 1000;
            };
            total += v < prev ? -v : v;
            prev = Math.max(prev, v);
        }
        return total;
    }
}
