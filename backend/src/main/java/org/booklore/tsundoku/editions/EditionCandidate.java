package org.booklore.tsundoku.editions;

import java.util.List;
import java.util.Set;

/**
 * What the edition matcher needs to know about one book. Kept free of JPA so the matching
 * rules can be unit-tested directly.
 *
 * @param hasAudio a book with at least one audiobook file
 * @param hasText  a book with at least one readable (non-audio) book file
 */
public record EditionCandidate(
        long id,
        String title,
        List<String> authors,
        String seriesName,
        Float seriesNumber,
        Set<String> isbns,
        String hardcoverBookId,
        boolean hasAudio,
        boolean hasText) {
}
