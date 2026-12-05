package org.booklore.tsundoku.integration;

/** What a tool reports about a queued book (hl-67n.44). */
public enum AcquisitionState {
    /** Looking for a release. */
    SEARCHING,
    /** A release was sent to a download client; progress is 0 to 100. */
    DOWNLOADING,
    /** The file was handed to the library (BookDrop); the library shows it once it is imported. */
    IMPORTED,
    /** Gave up; the message says why. A later report (a retry) replaces it. */
    FAILED
}
