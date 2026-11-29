package org.booklore.tsundoku.matching;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.BookMetadata;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.TagField;
import org.jaudiotagger.tag.id3.AbstractID3v2Frame;
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX;
import org.jaudiotagger.tag.mp4.field.Mp4TagReverseDnsField;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tsundoku: the series of an audiobook, from what the file and its folder already say (hl-67n.33).
 *
 * <p>Upstream reads the series name only from the Grouping tag and takes the track number as the
 * series number, so a single-file m4b ("track 1/1") became "#1 of 1" with no series, and the
 * refresh then filled in the ebook's series and Kindle ASIN. Audiobooks ripped with Libation or
 * similar tools carry SERIES, PART and AUDIBLE_ASIN tags; older ones say it in the title
 * ("The Hobgoblin Riot: Dominion of Blades, Book 2 (Unabridged)") or in an audiobookshelf-style
 * folder ("Dominion of Blades/Book 2 - The Hobgoblin Riot/"). Seen with Dungeon Crawler Carl
 * (Jarod, 11-28).
 *
 * <p>Order: SERIES/PART tags, then the Grouping tag (with a number from the patterns below), then
 * the title, album or subtitle, then the folders. "(Unabridged)" and a trailing ": Series, Book N"
 * come off the title.
 */
@Slf4j
public final class AudiobookSeries {

    static final String SERIES = "SERIES";
    static final String PART = "PART";
    static final String AUDIBLE_ASIN = "AUDIBLE_ASIN";
    static final String SUBTITLE = "SUBTITLE";
    static final String TITLE_TAG = "TSUNDOKU_TITLE_TAG";
    private static final String[] FREEFORM_KEYS = {SERIES, PART, AUDIBLE_ASIN, SUBTITLE, "SERIES-PART", "ASIN"};

    private static final String NUM = "(\\d+(?:\\.\\d+)?)";
    private static final Pattern NUMBER = Pattern.compile(NUM);
    private static final String BOOK_WORD = "(?:book|bk\\.?|vol\\.?|volume|part|no\\.?|#)";
    /** A subtitle that is only the series: "Dungeon Crawler Carl, Book 6". */
    private static final Pattern SERIES_ONLY = Pattern.compile("^(.+?),?\\s+" + BOOK_WORD + "\\s*" + NUM + "\\s*$", Pattern.CASE_INSENSITIVE);
    /** An audiobookshelf book folder: "Book 2 - The Hobgoblin Riot", "Vol. 3 - ...", "02 - ...". */
    private static final Pattern BOOK_FOLDER = Pattern.compile("^(?:" + BOOK_WORD + "\\s*)?" + NUM + "\\s*[-–—.]\\s*(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNABRIDGED = Pattern.compile("\\s*[(\\[](?:un)?abridged[)\\]]\\s*", Pattern.CASE_INSENSITIVE);

    private AudiobookSeries() {
    }

    /** The extracted metadata with series, series number, title and Audible id corrected from the tags and folders. */
    public static BookMetadata apply(BookMetadata extracted, Tag tag, File file) {
        return apply(extracted, tag, file, null);
    }

    /**
     * As above; when jaudiotagger misses SERIES or AUDIBLE_ASIN, also asks ffprobe. jaudiotagger drops
     * freeform MP4 tags outside the com.apple.iTunes namespace, and the "tone" tagger (audiobookshelf,
     * Libation) writes them under com.pilabor.tone.
     */
    public static BookMetadata apply(BookMetadata extracted, Tag tag, File file, Path ffprobe) {
        try {
            Map<String, String> tags = freeform(tag);
            if (ffprobe != null && file != null && (!tags.containsKey(SERIES) || !tags.containsKey(AUDIBLE_ASIN))) {
                ffprobeTags(ffprobe, file).forEach(tags::putIfAbsent);
            }
            if (tag != null && notBlank(tag.getFirst(FieldKey.TITLE))) {
                tags.put(TITLE_TAG, tag.getFirst(FieldKey.TITLE)); // upstream titles the book from the album
            }
            return apply(extracted, tags, tag == null ? null : tag.getFirst(FieldKey.GROUPING), file);
        } catch (RuntimeException e) {
            // never lose the file's metadata over this: keep upstream's result
            log.warn("Audiobook series: could not read the series of {}: {}", file == null ? null : file.getName(), e.getMessage());
            return extracted;
        }
    }

    static BookMetadata apply(BookMetadata in, Map<String, String> tags, String grouping, File file) {
        if (in == null) {
            return null;
        }
        String title = clean(in.getTitle());
        String seriesName = null;
        Float number = null;

        // the title itself may carry the series; take it off either way
        Parsed fromTitle = parseTitle(title);
        if (fromTitle != null) {
            title = fromTitle.title;
        }

        String tagSeries = tags.get(SERIES);
        if (notBlank(tagSeries)) {
            seriesName = tagSeries.trim();
            number = number(tags.get(PART));
            if (number == null) {
                number = number(tags.get("SERIES-PART"));
            }
        } else if (notBlank(grouping)) {
            // upstream's convention: Grouping is the series, the track is the book ("Harry Potter", 3/7)
            seriesName = grouping.trim();
            number = in.getSeriesNumber();
        }

        Parsed fromSubtitle = parseSeriesOnly(tags.get(SUBTITLE));
        Parsed fromTitleTag = parseTitle(clean(tags.get(TITLE_TAG)));
        Parsed folder = parseFolder(file);
        // "Author/Book 1 - Title/": the folder above is the author, not a series
        boolean folderIsAuthor = folder != null && in.getAuthors() != null
                && in.getAuthors().stream().anyMatch(author -> sameSeries(author, folder.series));
        Parsed fromFolder = folderIsAuthor ? null : folder;
        for (Parsed p : new Parsed[]{fromTitle, fromTitleTag, fromSubtitle, fromFolder}) {
            if (p == null) {
                continue;
            }
            if (seriesName == null) {
                seriesName = p.series;
                number = p.number;
            } else if (number == null && sameSeries(seriesName, p.series)) {
                number = p.number;
            }
        }

        // without a Grouping tag, upstream's number and total are a track number and count ("1/1"), not the series'
        boolean groupingSeries = notBlank(grouping) && !notBlank(tagSeries);
        BookMetadata.BookMetadataBuilder out = in.toBuilder().title(title)
                .seriesName(seriesName).seriesNumber(seriesName == null ? null : number)
                .seriesTotal(groupingSeries ? in.getSeriesTotal() : null);
        String asin = notBlank(tags.get(AUDIBLE_ASIN)) ? tags.get(AUDIBLE_ASIN) : tags.get("ASIN");
        if (notBlank(asin) && in.getAudibleId() == null) {
            out.audibleId(asin.trim());
        }
        return out.build();
    }

    record Parsed(String title, String series, Float number) {
    }

    static Parsed parseTitle(String title) {
        return SeriesInTitle.parse(title).map(p -> new Parsed(p.title(), p.series(), p.number())).orElse(null);
    }

    static Parsed parseSeriesOnly(String subtitle) {
        if (subtitle == null) {
            return null;
        }
        Matcher m = SERIES_ONLY.matcher(clean(subtitle));
        return m.matches() ? new Parsed(null, m.group(1).trim(), number(m.group(2))) : null;
    }

    /** ".../Series/Book 2 - Title/file.m4b": the series folder sits right above a numbered book folder. */
    static Parsed parseFolder(File file) {
        File bookDir = file == null ? null : file.getParentFile();
        File seriesDir = bookDir == null ? null : bookDir.getParentFile();
        if (seriesDir == null || seriesDir.getParentFile() == null) {
            return null; // the series folder must itself sit inside an author folder
        }
        Matcher m = BOOK_FOLDER.matcher(bookDir.getName());
        if (!m.matches() || !hasLetters(seriesDir.getName())) {
            return null;
        }
        return new Parsed(m.group(2).trim(), seriesDir.getName().trim(), number(m.group(1)));
    }

    /** Freeform tags by upper-case name: MP4 "----:com.apple.iTunes:SERIES", ID3 TXXX "SERIES", Vorbis "SERIES". */
    static Map<String, String> freeform(Tag tag) {
        Map<String, String> out = new HashMap<>();
        if (tag == null) {
            return out;
        }
        Iterator<TagField> fields = tag.getFields();
        for (Iterator<TagField> it = fields == null ? java.util.Collections.emptyIterator() : fields; it.hasNext(); ) {
            TagField field = it.next();
            String key = null;
            String value = null;
            if (field instanceof Mp4TagReverseDnsField dns) {
                key = dns.getDescriptor();
                value = dns.getContent();
            } else if (field instanceof AbstractID3v2Frame frame && frame.getBody() instanceof FrameBodyTXXX txxx) {
                key = txxx.getDescription();
                value = txxx.getTextWithoutTrailingNulls();
            }
            if (key != null && notBlank(value)) {
                out.putIfAbsent(key.trim().toUpperCase(Locale.ROOT), value.trim());
            }
        }
        for (String key : FREEFORM_KEYS) {
            if (!out.containsKey(key)) {
                try {
                    String v = tag.getFirst(key); // Vorbis comments (FLAC, Ogg, Opus) use plain keys
                    if (notBlank(v)) {
                        out.put(key, v.trim());
                    }
                } catch (RuntimeException ignored) {
                    // formats without free keys throw here; the loop above already covered them
                }
            }
        }
        return out;
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    /** The container's format tags by upper-case name, from ffprobe; empty on any failure or after 15 s. */
    static Map<String, String> ffprobeTags(Path ffprobe, File file) {
        Map<String, String> out = new HashMap<>();
        Process process = null;
        try {
            process = new ProcessBuilder(ffprobe.toAbsolutePath().toString(), "-v", "quiet", "-print_format", "json",
                    "-show_entries", "format_tags", file.getAbsolutePath())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            byte[] raw;
            try (InputStream in = process.getInputStream()) {
                raw = in.readNBytes(1 << 20); // tags only; a megabyte is plenty
            }
            if (!process.waitFor(15, TimeUnit.SECONDS) || process.exitValue() != 0) {
                return out;
            }
            JsonNode tags = JSON.readTree(raw).path("format").path("tags");
            for (Map.Entry<String, JsonNode> e : tags.properties()) {
                String key = e.getKey().trim().toUpperCase(Locale.ROOT);
                if (List.of(FREEFORM_KEYS).contains(key) && e.getValue().isString() && notBlank(e.getValue().asString())) {
                    out.put(key, e.getValue().asString().trim());
                }
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Audiobook series: ffprobe could not read the tags of {}: {}", file.getName(), e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
        return out;
    }

    private static String clean(String title) {
        return title == null ? null : UNABRIDGED.matcher(title).replaceAll(" ").trim();
    }

    private static boolean sameSeries(String a, String b) {
        return b != null && MatchCheck.words(a).equals(MatchCheck.words(b));
    }

    private static Float number(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = NUMBER.matcher(s);
        if (!m.find()) {
            return null;
        }
        try {
            return Float.parseFloat(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean hasLetters(String s) {
        return s != null && s.chars().anyMatch(Character::isLetter);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
