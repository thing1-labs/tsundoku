package org.booklore.tsundoku.metadata;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Genres that only name a format ("Audiobook", "Ebooks", "epub; ebook"). Readers and stores tag books
 * that way, so they arrive with metadata, but they say nothing about the files in this library: on
 * 12-09 the genre 'Audiobook' listed 288 books, 33 of them with an audio copy (hl-67n.108). Whether a
 * book has an audio copy is answered by its files (File Type filter), so these names are dropped
 * when genres come from metadata. A genre that also names a subject ("Children's Audiobooks",
 * "Fantasy eBooks") is kept. The list must match V15__Drop_format_genres.sql.
 */
public final class FormatGenres {

    static final Set<String> FORMAT_WORDS = Set.of(
            "audiobook", "audiobooks", "audio book", "audio books", "audio", "audible", "audible audio",
            "audio cd", "mp3", "m4b", "unabridged", "abridged",
            "ebook", "ebooks", "e-book", "e-books", "electronic book", "electronic books",
            "kindle", "kindle edition", "kindle ebook", "kindle ebooks", "epub", "mobi", "azw3", "pdf");

    private static final Pattern PARTS = Pattern.compile("\\s*[;,/|]\\s*");

    private FormatGenres() {
    }

    /** True when every part of the name (split on ; , / |) is a format word. */
    public static boolean isFormatOnly(String genre) {
        if (genre == null || genre.isBlank()) return false;
        for (String part : PARTS.split(genre.trim())) {
            String word = part.trim().replaceAll("[.\\s]+$", "").toLowerCase(Locale.ROOT);
            if (!word.isEmpty() && !FORMAT_WORDS.contains(word)) return false;
        }
        return true;
    }

    /** The genres without the format-only ones, in their original order. */
    public static Set<String> withoutFormats(Set<String> genres) {
        if (genres == null) return null;
        Set<String> kept = new LinkedHashSet<>();
        for (String genre : genres) {
            if (!isFormatOnly(genre)) kept.add(genre);
        }
        return kept;
    }
}
