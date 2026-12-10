package org.booklore.tsundoku.gallery;

import java.util.Locale;
import java.util.Optional;

/**
 * The catalogue protocols Tsundoku can read, each with its own built-in, tested code. A manifest can
 * only pick from this list: that is what keeps a downloaded manifest from running anything new.
 */
public enum SourceProtocol {
    /** Project Gutenberg's weekly pg_catalog.csv, searched locally; one EPUB fetched per click. */
    GUTENBERG_CATALOG,
    /**
     * Standard Ebooks: the open Atom new-releases feed (the 15 newest books); with the admin's
     * Patrons Circle e-mail, the full OPDS 2 catalogue (that feed answers 401 without it, checked
     * 2026-12-08).
     */
    STANDARD_EBOOKS,
    /** Wikisource's EPUB export of a work. */
    WIKISOURCE,
    /** LibriVox's api/feed/audiobooks. */
    LIBRIVOX,
    /** Internet Archive advanced search, public-domain audio collections. */
    INTERNET_ARCHIVE;

    public static Optional<SourceProtocol> parse(String s) {
        if (s == null) return Optional.empty();
        try {
            return Optional.of(valueOf(s.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
