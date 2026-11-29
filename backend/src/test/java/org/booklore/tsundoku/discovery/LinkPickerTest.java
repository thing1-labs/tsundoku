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
}
