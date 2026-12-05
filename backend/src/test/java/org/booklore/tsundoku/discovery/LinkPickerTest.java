package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LinkPickerTest {

    static Catalog.Author author(String id, String name, int books, String... knownFor) {
        return new Catalog.Author(id, name, null, null, books, List.of(knownFor), null);
    }

    static Catalog.Series series(String id, String name, String author, Integer primary) {
        return new Catalog.Series(id, name, author, primary, primary, null);
    }

    @Test
    void normalisesPersonNames() {
        assertThat(LinkPicker.personKey("Wight, Will")).isEqualTo("will wight");
        assertThat(LinkPicker.personKey("J.N. Chaney")).isEqualTo(LinkPicker.personKey("J. N. Chaney"));
    }

    @Test
    void prefersTheDuplicateWhoseBooksWeOwn() {
        var big = author("hardcover:1", "Will Wight", 40, "Something Else");
        var ours = author("hardcover:2", "Will Wight", 5, "Unsouled", "Soulsmith");
        assertThat(LinkPicker.author("Will Wight", List.of("Unsouled (Cradle Book 1)"), List.of(big, ours)))
                .hasValueSatisfying(a -> assertThat(a.id()).isEqualTo("hardcover:2"));
    }

    @Test
    void otherwiseTheOneWithMostBooks() {
        var small = author("hardcover:1", "Will Wight", 3);
        var big = author("hardcover:2", "Will Wight", 36);
        var other = author("hardcover:3", "Douglas Wight", 90);
        assertThat(LinkPicker.author("Wight, Will", List.of(), List.of(small, big, other)))
                .hasValueSatisfying(a -> assertThat(a.id()).isEqualTo("hardcover:2"));
    }

    @Test
    void noExactNameNoLink() {
        assertThat(LinkPicker.author("Will Wight", List.of(), List.of(author("hardcover:3", "Douglas Wight", 9)))).isEmpty();
    }

    @Test
    void seriesNeedsTheSameNameAndOneOfOurAuthors() {
        var cradle = series("hardcover:4968", "Cradle", "Will Wight", 12);
        var catsCradle = series("hardcover:41872", "Cat's Cradle", "Jo Rioux", 3);
        var otherCradle = series("hardcover:9", "Cradle", "Someone Else", 30);
        assertThat(LinkPicker.series("Cradle", List.of("Will Wight"), List.of(catsCradle, otherCradle, cradle)))
                .hasValueSatisfying(s -> assertThat(s.id()).isEqualTo("hardcover:4968"));
        assertThat(LinkPicker.series("Cradle", List.of("Nobody"), List.of(cradle))).isEmpty();
    }

    @Test
    void seriesWithoutKnownAuthorsOnlyWhenUnambiguous() {
        var a = series("hardcover:1", "Cradle", "Will Wight", 12);
        var b = series("hardcover:2", "Cradle", "Someone Else", 3);
        assertThat(LinkPicker.series("Cradle", List.of(), List.of(a))).isPresent();
        assertThat(LinkPicker.series("Cradle", List.of(), List.of(a, b))).isEmpty();
    }

    @Test
    void seriesNamesThatDifferOnlyInWordsForSeriesMatchByAuthor() {
        var found = List.of(series("1", "The Mistborn Saga", "Brandon Sanderson", 10),
                series("2", "The Mistborn Saga: The Original Trilogy", "Brandon Sanderson", 3),
                series("3", "Sprawl", "William Gibson", 3), series("4", "The Books of Babel", "Josiah Bancroft", 4),
                series("5", "Alcatraz vs. the Evil Librarians", "Brandon Sanderson", 6), series("6", "Babel", "David B.", 1),
                series("7", "Mercury Series", "Robert Kroese", 0), series("8", "Mercury", "Robert Kroese", 5),
                series("9", "Fractured Era", "Autumn Kalquist", 8));
        assertThat(pick("Mistborn", "Brandon Sanderson", found)).isEqualTo("1");
        assertThat(pick("Sprawl Trilogy", "William Gibson", found)).isEqualTo("3");
        assertThat(pick("Babel", "Josiah Bancroft", found)).isEqualTo("4");
        assertThat(pick("Alcatraz Versus the Evil Librarians", "Brandon Sanderson", found)).isEqualTo("5");
        assertThat(pick("Mercury Series", "Robert Kroese", found)).as("not the empty record").isEqualTo("8");
        assertThat(pick("Sprawl Trilogy", "Someone Else", found)).isNull();
        assertThat(pick("Fractured Era Legacy", "Autumn Kalquist", found)).as("may be another series").isNull();
        assertThat(LinkPicker.seriesByCore("Sprawl Trilogy", List.of(), found)).isEmpty();
    }

    private static String pick(String name, String author, List<Catalog.Series> found) {
        return LinkPicker.seriesByCore(name, List.of(author), found).map(Catalog.Series::id).orElse(null);
    }

    @Test
    void nearMatchesPutNameAndAuthorFirstAndLeaveOutEmptyRecords() {
        var found = List.of(series("1", "Dragonlord", "Joanne Bertin", 3), series("2", "Frankenstein: New World", "Mike Mignola", 1),
                series("3", "Frankenstein", "Dean Koontz", 0), series("4", "The World of Hellboy", "Mike Mignola", 14),
                series("5", "The Young Frankenstein", "Kenneth Oppel", 2), series("2", "Frankenstein: New World", "Mike Mignola", 1));
        assertThat(LinkPicker.nearMatches("Frankenstein", List.of("Mike Mignola"), found)).extracting(Catalog.Series::id)
                .containsExactly("2", "4", "5");
    }

    // ---- hl-67n.60: names from files ----

    @Test
    void aTrailingBookAndALeadingAuthorAreNotPartOfTheSeriesName() {
        List<Catalog.Series> found = List.of(series("hardcover:9", "He Who Fights with Monsters", "Shirtaloon", 12));
        assertThat(LinkPicker.seriesByCore("He Who Fights with Monsters Book", List.of("Shirtaloon"), found)).isPresent();
        assertThat(LinkPicker.seriesByCore("Shirtaloon - He Who Fights with Monsters", List.of("Shirtaloon, Travis Deverell"), found))
                .map(Catalog.Series::id).contains("hardcover:9");
    }

    @Test
    void anAuthorsNameIsOnlyCutWhenSomethingIsLeft() {
        assertThat(LinkPicker.seriesCore("Shirtaloon", List.of("Shirtaloon"))).isEqualTo("shirtaloon");
        assertThat(LinkPicker.seriesCore("Discworld", List.of("Terry Pratchett"))).isEqualTo("discworld");
        assertThat(LinkPicker.seriesCore("Terry Pratchett's Discworld", List.of("Terry Pratchett"))).isEqualTo("discworld");
    }
}
