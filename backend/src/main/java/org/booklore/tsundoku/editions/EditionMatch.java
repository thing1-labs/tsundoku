package org.booklore.tsundoku.editions;

import java.util.List;

/**
 * A suggested pairing of an audiobook-only book with an ebook-only book that look like the same work.
 *
 * @param ambiguous true when either book also matches another book at the same confidence,
 *                  so the user has to pick
 */
public record EditionMatch(
        long audiobookBookId,
        long ebookBookId,
        Confidence confidence,
        List<String> reasons,
        boolean ambiguous) {

    public enum Confidence {
        /** Safe to combine without looking closely. */
        HIGH,
        /** Probably the same work; worth a glance. */
        MEDIUM
    }
}
