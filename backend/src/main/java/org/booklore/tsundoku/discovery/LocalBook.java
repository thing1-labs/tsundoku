package org.booklore.tsundoku.discovery;

import java.util.List;
import java.util.Set;

/** What ownership matching needs to know about a book in the library. Formats: EBOOK, AUDIOBOOK. */
public record LocalBook(
        long id,
        String title,
        List<String> authors,
        String seriesName,
        Float seriesNumber,
        Set<String> isbns,
        String hardcoverBookId,
        Set<String> formats,
        String asin) {

    /** Without an ASIN. */
    public LocalBook(long id, String title, List<String> authors, String seriesName, Float seriesNumber, Set<String> isbns,
                     String hardcoverBookId, Set<String> formats) {
        this(id, title, authors, seriesName, seriesNumber, isbns, hardcoverBookId, formats, null);
    }
}
