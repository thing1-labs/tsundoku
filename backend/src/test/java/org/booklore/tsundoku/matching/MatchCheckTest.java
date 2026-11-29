package org.booklore.tsundoku.matching;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MatchCheckTest {

    @Test
    void sameBookWithSeriesSuffixesAndSubtitlesAgrees() {
        assertThat(MatchCheck.titlesAgree("This Inevitable Ruin: Dungeon Crawler Carl Book 7", "This Inevitable Ruin", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("This Inevitable Ruin", "This Inevitable Ruin", "Dungeon Crawler Carl Book 7")).isTrue();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl, Book 2 - Carl's Doomsday Scenario", "Carl's Doomsday Scenario", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("The Hobbit (Unabridged)", "Hobbit", "or There and Back Again")).isTrue();
        assertThat(MatchCheck.titlesAgree("The Hobbit", "The Hobbit, or There and Back Again", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Dune Deluxe Edition", "Dune", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Guards! Guards!", "Discworld: Guards! Guards!", null)).isTrue();
    }

    /** Correct ISBNs from the dev library whose titles are just written differently. */
    @Test
    void sameBookWrittenDifferentlyAgrees() {
        assertThat(MatchCheck.titlesAgree("Green Tea Tiving", "Green Tea Living: A Japan-Inspired Guide to Eco-friendly Habits, Health, and Happiness", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Psycho Shop", "Psychoshop", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("The 4-Hour Workweek, Expanded and Updated",
                "The 4-Hour Workweek: Escape 9-5, Live Anywhere, and Join the New Rich", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Twelve Years a Slave", "12 Years A Slave", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Opus: The Complete Library",
                "Berkley Breathed's Opus: The Complete Library - Sunday Comics: 2003 - 2008", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("The Umbrella Academy_ Hotel Oblivion #3 - Gerard Way",
                "The Umbrella Academy Volume 3: Hotel Oblivion", null)).isTrue();
    }

    @Test
    void anotherBookInTheSeriesDisagrees() {
        assertThat(MatchCheck.titlesAgree("This Inevitable Ruin: Dungeon Crawler Carl Book 7", "Dungeon Crawler Carl", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("This Inevitable Ruin", "Dungeon Crawler Carl", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl, Book 2 - Carl's Doomsday Scenario", "Dungeon Crawler Carl", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl: Book 1", "Carl's Doomsday Scenario", "Dungeon Crawler Carl Book 2")).isFalse();
        assertThat(MatchCheck.titlesAgree("Bloom County Digital Library Volume Two", "Bloom County Digital Library Vol. 1", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Ready Player Two", "Ready Player One", null)).isFalse();
    }

    /** Jarod's rule (hl-67n.24, 11-18): a library title that is just the series name is book 1 only. */
    @Test
    void aSeriesNameAgreesOnlyWithBookOne() {
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl", "This Inevitable Ruin", "Dungeon Crawler Carl Book 7")).isFalse();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl", "Carl's Doomsday Scenario: Dungeon Crawler Carl, Book 2", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl", "The Gate of the Feral Gods", "Dungeon Crawler Carl #4")).isFalse();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl", "This Inevitable Ruin: A Dungeon Crawler Carl Novel", null)).isFalse();

        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl", "Dungeon Crawler Carl", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl", "Dungeon Crawler Carl", "Dungeon Crawler Carl Book 1")).isTrue();
        assertThat(MatchCheck.titlesAgree("Dungeon Crawler Carl", "Dungeon Crawler Carl: Book 1", null)).isTrue();
        // a series name in front of the title is not the same thing: the title is still ours
        assertThat(MatchCheck.titlesAgree("Guards! Guards!", "Discworld 8: Guards! Guards!", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Leviathan Wakes", "Leviathan Wakes", "The Expanse Book 1")).isTrue();
    }

    @Test
    void unrelatedBooksDisagree() {
        assertThat(MatchCheck.titlesAgree("It", "It Ends with Us", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Dune Messiah", "Dune", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Dune", "Dune Messiah", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Foundation and Empire", "Foundation", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("The Shining", "Doctor Sleep", null)).isFalse();
        assertThat(MatchCheck.titlesAgree("Harry Potter and the Chamber of Secrets", "Harry Potter and the Goblet of Fire", null)).isFalse();
    }

    @Test
    void unknownTitlesNeverBlockAMatch() {
        assertThat(MatchCheck.titlesAgree(null, "Anything", null)).isTrue();
        assertThat(MatchCheck.titlesAgree("Anything", "", null)).isTrue();
    }

    // ---- books about books (hl-67n.33) ---------------------------------------------------------

    @Test
    void aSummaryOrStudyGuideIsABookAboutOurs() {
        assertThat(MatchCheck.isCompanionTo("Critical Mass", "SUMMARY OF CRITICAL MASS - A Guide To Daniel Suarez's Book", null)).isTrue();
        assertThat(MatchCheck.isCompanionTo("The Fifth Season", "Study Guide: The Fifth Season by N. K. Jemisin", null)).isTrue();
        assertThat(MatchCheck.isCompanionTo("Atomic Habits", "Atomic Habits", "Workbook")).isTrue();
    }

    @Test
    void aTitleThatIsItselfAGuideOrWorkbookStaysOurs() {
        assertThat(MatchCheck.isCompanionTo("The Hitchhiker's Guide to the Galaxy", "The Hitchhiker's Guide to the Galaxy", null)).isFalse();
        assertThat(MatchCheck.isCompanionTo("The Anxiety Workbook", "The Anxiety Workbook", "A 7-Week Plan")).isFalse();
        assertThat(MatchCheck.isCompanionTo("Critical Mass", "Critical Mass", "Daemon Book 3")).isFalse();
    }

    // ---- authors ---------------------------------------------------------------------------------

    @Test
    void authorsAgreeOnASharedSurnameHoweverTheNameIsWritten() {
        assertThat(MatchCheck.authorsAgree(List.of("Terry Pratchett"), List.of("Pratchett, Terry"))).isTrue();
        assertThat(MatchCheck.authorsAgree(List.of("N. K. Jemisin"), List.of("N.K. Jemisin"))).isTrue();
        assertThat(MatchCheck.authorsAgree(List.of("Martin Luther King Jr."), List.of("Martin Luther King"))).isTrue();
        assertThat(MatchCheck.authorsAgree(List.of("Sun Tzu", "Lionel Giles"), List.of("Lionel Giles (translator)", "Tzu, Sun"))).isTrue();
        assertThat(MatchCheck.authorsAgree(List.of("Neil Gaiman"), List.of("Neil Gaimen"))).isTrue(); // a typo
    }

    @Test
    void differentAuthorsDoNotAgree() {
        assertThat(MatchCheck.authorsAgree(List.of("N. K. Jemisin"), List.of("Book Summary Press"))).isFalse();
        assertThat(MatchCheck.authorsAgree(List.of("Daniel Suarez"), List.of("Bookhabits"))).isFalse();
        assertThat(MatchCheck.authorsAgree(List.of("Lionel Giles"), List.of("Thomas Cleary (translator)"))).isFalse();
    }

    @Test
    void noUsableAuthorOnEitherSideIsNotAReasonToReject() {
        assertThat(MatchCheck.authorsAgree(List.of(), List.of("Neil Gaiman"))).isTrue();
        assertThat(MatchCheck.authorsAgree(null, List.of("Neil Gaiman"))).isTrue();
        assertThat(MatchCheck.authorsAgree(List.of("Unknown"), List.of("Neil Gaiman"))).isTrue();
        assertThat(MatchCheck.authorsAgree(List.of("Neil Gaiman"), List.of())).isTrue();
    }
}
