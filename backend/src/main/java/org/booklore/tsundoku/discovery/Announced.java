package org.booklore.tsundoku.discovery;

import java.time.Year;
import java.time.ZoneOffset;

import org.booklore.tsundoku.catalog.Catalog;

/**
 * A book the catalogue dates after this year: announced, not written or not out yet. Hardcover
 * lists a series' planned books ahead of time ("Untitled Stormlight Archive #6", 2031), and
 * counting them made "you have 5 of 10" out of a series with five books (hl-67n.111). They stay
 * on the page, marked, and stay out of every count. The year is all Hardcover gives for most of
 * them; a book due later this year still counts.
 */
final class Announced {

    private Announced() {
    }

    static boolean is(Catalog.Book book, int thisYear) {
        return book != null && book.releaseYear() != null && book.releaseYear() > thisYear;
    }

    static int thisYear() {
        return Year.now(ZoneOffset.UTC).getValue();
    }
}
