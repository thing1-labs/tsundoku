package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.matching.SameBook;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OwnershipIndexTest {

    static Catalog.Book book(String id, String title, String author, String series, Float pos, String... isbns) {
        return new Catalog.Book(id, title, null, null, null, 2020, null, 10, List.of(new Catalog.AuthorRef(null, author)),
                series == null ? List.of() : List.of(new Catalog.SeriesRef("hardcover:s", series, pos)),
                false, null, null, List.of(isbns), null);
    }

    static LocalBook local(long id, String title, String author, String series, Float pos, Set<String> formats, String... isbns) {
        return new LocalBook(id, title, List.of(author), series, pos, Set.of(isbns), null, formats);
    }

    @Test
    void matchesAnEditionsOwnTitle() {
        // Tsundoku (hl-67n.39): the US edition's title, not Hardcover's book title
        var lb = local(1, "Harry Potter and the Sorcerer's Stone", "J.K. Rowling", null, null, Set.of("EBOOK"));
        var hp1 = new Catalog.Book("hardcover:328491", "Harry Potter and the Philosopher's Stone", null, null, null, 1997, null, 10,
                List.of(new Catalog.AuthorRef(null, "J.K. Rowling")), List.of(), false, null, null, List.of(), null,
                List.of(), List.of("Harry Potter and the Sorcerer's Stone"));
        assertThat(new OwnershipIndex(List.of(lb)).match(List.of(hp1))).containsKey("hardcover:328491");
    }

    @Test
    void matchesAnAsin() {
        var lb = new LocalBook(1, "Totally different", List.of("Nobody"), null, null, Set.of(), null, Set.of("EBOOK"), "b00728dyro");
        var hp1 = new Catalog.Book("hardcover:328491", "Harry Potter and the Philosopher's Stone", null, null, null, 1997, null, 10,
                List.of(new Catalog.AuthorRef(null, "J.K. Rowling")), List.of(), false, null, null, List.of(), null,
                List.of("B00728DYRO"), List.of());
        assertThat(new OwnershipIndex(List.of(lb)).match(List.of(hp1))).containsKey("hardcover:328491");
    }

    @Test
    void anEditionTitleByAnotherAuthorIsNotOurs() {
        var lb = local(1, "Harry Potter and the Sorcerer's Stone", "Someone Else", null, null, Set.of("EBOOK"));
        var hp1 = new Catalog.Book("hardcover:328491", "Harry Potter and the Philosopher's Stone", null, null, null, 1997, null, 10,
                List.of(new Catalog.AuthorRef(null, "J.K. Rowling")), List.of(), false, null, null, List.of(), null,
                List.of(), List.of("Harry Potter and the Sorcerer's Stone"));
        assertThat(new OwnershipIndex(List.of(lb)).match(List.of(hp1))).isEmpty();
    }

    @Test
    void matchesOnHardcoverIdFirst() {
        var lb = new LocalBook(1, "Totally different", List.of("Nobody"), null, null, Set.of(), "606526", Set.of("EBOOK"));
        var owned = new OwnershipIndex(List.of(lb)).match(List.of(book("hardcover:606526", "Waybound", "Will Wight", null, null)));
        assertThat(owned).containsKey("hardcover:606526");
    }

    @Test
    void matchesIsbn10AgainstIsbn13() {
        var lb = local(1, "Something", "Someone", null, null, Set.of("EBOOK"), "1959001671");
        var owned = new OwnershipIndex(List.of(lb)).match(List.of(book("hardcover:1", "Other", "Other", null, null, "9781959001676")));
        assertThat(owned).containsKey("hardcover:1");
    }

    @Test
    void matchesTitleIgnoringSubtitleWhenAnAuthorOverlaps() {
        var lb = local(7, "Waybound: Cradle, Book 12", "Will Wight", null, null, Set.of("AUDIOBOOK"));
        Map<String, OwnershipIndex.Owned> owned = new OwnershipIndex(List.of(lb))
                .match(List.of(book("hardcover:1", "Waybound", "Will Wight", "Cradle", 12f)));
        assertThat(owned.get("hardcover:1").bookIds()).containsExactly(7L);
        assertThat(owned.get("hardcover:1").formats()).containsExactly("AUDIOBOOK");
    }

    @Test
    void sameTitleByAnotherAuthorIsNotOurs() {
        var lb = local(1, "Waybound", "Somebody Else", null, null, Set.of("EBOOK"));
        assertThat(new OwnershipIndex(List.of(lb)).match(List.of(book("hardcover:1", "Waybound", "Will Wight", null, null)))).isEmpty();
    }

    @Test
    void combinesFormatsOfSeveralLibraryBooks() {
        var ebook = local(1, "Dreadgod", "Will Wight", null, null, Set.of("EBOOK"));
        var audio = local(2, "Dreadgod (Unabridged)", "Will Wight", null, null, Set.of("AUDIOBOOK"));
        var owned = new OwnershipIndex(List.of(ebook, audio)).match(List.of(book("hardcover:1", "Dreadgod", "Will Wight", null, null)));
        assertThat(owned.get("hardcover:1").bookIds()).containsExactly(1L, 2L);
        assertThat(owned.get("hardcover:1").formats()).containsExactly("AUDIOBOOK", "EBOOK");
    }

    @Test
    void seriesNumberMatchesOnlyWhenTheTitleMatchedNothing() {
        // Library metadata says "This Inevitable Ruin" is #1; its title must win, so book 1 stays unowned.
        var ruin = local(1, "This Inevitable Ruin", "Matt Dinniman", "Dungeon Crawler Carl", 1f, Set.of("EBOOK"));
        var oddTitle = local(2, "DCC Book Two", "Matt Dinniman", "Dungeon Crawler Carl", 2f, Set.of("EBOOK"));
        var owned = new OwnershipIndex(List.of(ruin, oddTitle)).match(List.of(
                book("hardcover:1", "Dungeon Crawler Carl", "Matt Dinniman", "Dungeon Crawler Carl", 1f),
                book("hardcover:2", "Carl's Doomsday Scenario", "Matt Dinniman", "Dungeon Crawler Carl", 2f),
                book("hardcover:7", "This Inevitable Ruin", "Matt Dinniman", "Dungeon Crawler Carl", 7f)));
        assertThat(owned).containsOnlyKeys("hardcover:2", "hardcover:7");
        assertThat(owned.get("hardcover:7").bookIds()).containsExactly(1L);
        assertThat(owned.get("hardcover:2").bookIds()).containsExactly(2L);
    }

    @Test
    void convertsIsbn10ToIsbn13() {
        assertThat(SameBook.isbn10to13("1959001671")).isEqualTo("9781959001676");
        assertThat(SameBook.isbn10to13("043942089X")).isEqualTo("9780439420891");
    }

    // ---- hl-67n.27: the shared title rule, behind a switch until the changed answers are reviewed ----

    private static final Set<String> EBOOK = Set.of("EBOOK");

    @Test
    void theLenientTitleRuleOwnsWhatOnlyTheTitleCheckAccepted() {
        var ours = List.of(
                local(1, "Psychoshop", "Alfred Bester", null, null, EBOOK),
                local(2, "Dune Deluxe Edition", "Frank Herbert", null, null, EBOOK));
        var theirs = List.of(
                book("hardcover:1", "Psycho Shop", "Alfred Bester", null, null),
                book("hardcover:2", "Dune", "Frank Herbert", null, null));

        assertThat(new OwnershipIndex(ours).match(theirs)).isEmpty();
        assertThat(new OwnershipIndex(ours, true).match(theirs)).containsOnlyKeys("hardcover:1", "hardcover:2");
    }

    @Test
    void theLenientRuleStillNeedsTheAuthorAndRefusesSummariesAndOtherVolumes() {
        var ours = List.of(
                local(1, "Dune", "Frank Herbert", null, null, EBOOK),
                local(2, "The Stand", "Stephen King", null, null, EBOOK),
                local(3, "Mistborn Volume 2", "Brandon Sanderson", null, null, EBOOK));
        var theirs = List.of(
                book("hardcover:1", "Summary of Dune", "Frank Herbert", null, null),
                book("hardcover:2", "The Stand", "Someone Else", null, null),
                book("hardcover:3", "Mistborn Volume 1", "Brandon Sanderson", null, null));

        assertThat(new OwnershipIndex(ours, true).match(theirs)).isEmpty();
    }

    @Test
    void aComicVineIssueIsOwnedBySeriesAndNumberAloneButAHardcoverBookStillNeedsTheAuthor() {
        var ours = List.of(local(1, "Adventure Time #18", "Ryan North", "Adventure Time", 18f, EBOOK));
        var issue = new Catalog.Book("comicvine:4000-9", "Adventure Time #18: Something", null, null, null, 2013, null, null,
                List.of(), List.of(new Catalog.SeriesRef("comicvine:4050-1", "Adventure Time", 18f)), false, null, null, List.of(), null);
        var hcBook = book("hardcover:5", "Something else", "Someone Else", "Adventure Time", 18f);

        assertThat(new OwnershipIndex(ours).match(List.of(issue))).containsOnlyKeys("comicvine:4000-9");
        assertThat(new OwnershipIndex(ours).match(List.of(hcBook))).isEmpty();
    }
}
