package org.booklore.tsundoku.matching;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SameBookTest {

    @Test
    void anUnknownTitleIsNotTheSameBook() {
        assertThat(SameBook.sameTitle(null, "Dune", null)).isFalse();
        assertThat(SameBook.sameTitle("Dune", " ", null)).isFalse();
    }

    @Test
    void spellingSlipsAndEditionWordsAreTheSameBookButASummaryIsNot() {
        assertThat(SameBook.sameTitle("Psychoshop", "Psycho Shop", null)).isTrue();
        assertThat(SameBook.sameTitle("Dune Deluxe Edition", "Dune", null)).isTrue();
        assertThat(SameBook.sameTitle("Dune", "Summary of Dune", null)).isFalse();
        assertThat(SameBook.sameTitle("Dune", "Dune Messiah", null)).isFalse();
    }

    @Test
    void anotherVolumeOrALongerTitleIsNotTheSameBook() {
        assertThat(SameBook.sameTitle("The Sandman Vol. 1", "The Sandman #37: I Woke Up and One Of Us Was Crying", null)).isFalse();
        assertThat(SameBook.sameTitle("B.P.R.D.", "B.P.R.D. Hell on Earth, Vol. 2: Gods and Monsters", null)).isFalse();
        assertThat(SameBook.sameTitle("Fire & Blood", "Fire & Blood, Part II", null)).isFalse();
        assertThat(SameBook.sameTitle("Artemis Fowl", "Artemis Fowl files", null)).isFalse();
        assertThat(SameBook.sameTitle("Hellboy and the B.P.R.D.", "Hellboy & B.P.R.D. Omnibus: 1946-1948", null)).isFalse();
        assertThat(SameBook.sameTitle("The Sandman Vol. 1", "Sandman Special #1: The Song of Orpheus", null)).isFalse();
        assertThat(SameBook.sameTitle("The Sandman Vol. 1", "The Annotated Sandman, Vol. 1", null)).isFalse();
        assertThat(SameBook.sameTitle("Middlegame (Alchemical Journeys, 1)", "Middle Game", null)).isTrue();
        assertThat(SameBook.sameTitle("Twelve Years a Slave", "12 Years A Slave", null)).isTrue();
    }

    @Test
    void surnamesAreReadAsTheTitleCheckReadsThem() {
        assertThat(SameBook.surnames(List.of("Pratchett, Terry", "Neil Gaiman"))).containsExactly("pratchett", "gaiman");
    }
}
