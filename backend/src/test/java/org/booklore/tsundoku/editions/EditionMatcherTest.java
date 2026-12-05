package org.booklore.tsundoku.editions;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EditionMatcherTest {

    private static EditionCandidate audio(long id, String title, String author) {
        return new EditionCandidate(id, title, List.of(author), null, null, Set.of(), null, true, false);
    }

    private static EditionCandidate ebook(long id, String title, String author) {
        return new EditionCandidate(id, title, List.of(author), null, null, Set.of(), null, false, true);
    }

    @Test
    void sameTitleAndAuthorIsHigh() {
        List<EditionMatch> m = EditionMatcher.match(List.of(
                audio(1, "The Name of the Wind (Unabridged)", "Patrick Rothfuss"),
                ebook(2, "Name of the Wind", "Patrick Rothfuss")), Set.of());
        assertThat(m).singleElement().satisfies(x -> {
            assertThat(x.audiobookBookId()).isEqualTo(1);
            assertThat(x.ebookBookId()).isEqualTo(2);
            assertThat(x.confidence()).isEqualTo(EditionMatch.Confidence.HIGH);
            assertThat(x.ambiguous()).isFalse();
        });
    }

    @Test
    void isbn10OnOneSideMatchesIsbn13OnTheOther() {
        // hl-67n.27: the audiobook carries the ISBN-10, the ebook the ISBN-13 of the same book.
        EditionCandidate a = new EditionCandidate(1, "Harry Potter and the Sorcerer's Stone", List.of("J. K. Rowling"),
                null, null, Set.of("0-439-42089-X"), null, true, false);
        EditionCandidate t = new EditionCandidate(2, "Sorcerer's Stone", List.of("Someone Else"),
                null, null, Set.of("9780439420891"), null, false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).singleElement()
                .satisfies(x -> assertThat(x.reasons()).contains("Same ISBN"));
    }

    @Test
    void subtitleDifferenceIsMedium() {
        List<EditionMatch> m = EditionMatcher.match(List.of(
                audio(1, "He Who Fights with Monsters", "Shirtaloon"),
                ebook(2, "He Who Fights with Monsters: A LitRPG Adventure", "Shirtaloon")), Set.of());
        assertThat(m).singleElement().extracting(EditionMatch::confidence).isEqualTo(EditionMatch.Confidence.MEDIUM);
    }

    @Test
    void differentSeriesNumbersNeverMatch() {
        EditionCandidate a = new EditionCandidate(1, "He Who Fights with Monsters", List.of("Shirtaloon"),
                "He Who Fights with Monsters", 1f, Set.of(), null, true, false);
        EditionCandidate t = new EditionCandidate(2, "He Who Fights with Monsters 9", List.of("Shirtaloon"),
                "He Who Fights with Monsters", 9f, Set.of(), null, false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).isEmpty();
    }

    @Test
    void wrongSeriesNumberWithSameTitleIsMediumWithWarning() {
        EditionCandidate a = new EditionCandidate(1, "The Eye of the Bedlam Bride", List.of("Matt Dinniman"),
                "Dungeon Crawler Carl", 1f, Set.of(), null, true, false);
        EditionCandidate t = new EditionCandidate(2, "The Eye of the Bedlam Bride", List.of("Matt Dinniman"),
                "Dungeon Crawler Carl", 6f, Set.of(), null, false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).singleElement().satisfies(x -> {
            assertThat(x.confidence()).isEqualTo(EditionMatch.Confidence.MEDIUM);
            assertThat(x.reasons()).anyMatch(r -> r.startsWith("Series numbers differ (#1 vs #6)"));
        });
    }

    @Test
    void seriesEntryAloneWithUnrelatedTitlesIsNotSuggested() {
        EditionCandidate a = new EditionCandidate(1, "Dungeon Crawler Carl: A LitRPG/Gamelit Adventure", List.of("Matt Dinniman"),
                "Dungeon Crawler Carl", 1f, Set.of(), null, true, false);
        EditionCandidate t = new EditionCandidate(2, "This Inevitable Ruin: Dungeon Crawler Carl Book 7", List.of("Matt Dinniman"),
                "Dungeon Crawler Carl", 1f, Set.of(), null, false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).isEmpty();
    }

    @Test
    void titleAfterSeriesMarkerIsUsed() {
        assertThat(EditionMatcher.match(List.of(
                audio(1, "Dungeon Crawler Carl, Book 2 - Carl's Doomsday Scenario", "Matt Dinniman"),
                ebook(2, "Carl's Doomsday Scenario", "Matt Dinniman")), Set.of())).singleElement()
                .extracting(EditionMatch::confidence).isEqualTo(EditionMatch.Confidence.MEDIUM);
    }

    @Test
    void seriesNumberWithoutSeriesNameIsIgnored() {
        EditionCandidate a = new EditionCandidate(1, "Dreadgod: Cradle, Book 11", List.of("Will Wight"), null, 1f, Set.of(), null, true, false);
        EditionCandidate t = new EditionCandidate(2, "Dreadgod", List.of("Will Wight"), "Cradle", 11f, Set.of(), null, false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).hasSize(1);
    }

    @Test
    void sameSeriesEntryWithDifferentTitlesIsMedium() {
        EditionCandidate a = new EditionCandidate(1, "Unsouled", List.of("Will Wight"), "Cradle", 1f, Set.of(), null, true, false);
        EditionCandidate t = new EditionCandidate(2, "Unsouled: Cradle Book 1", List.of("Will Wight"), "Cradle", 1f, Set.of(), null, false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).singleElement()
                .extracting(EditionMatch::confidence).isEqualTo(EditionMatch.Confidence.MEDIUM);
    }

    @Test
    void sharedIsbnIsHighEvenWithDifferentTitles() {
        EditionCandidate a = new EditionCandidate(1, "Some Audio Title", List.of("X"), null, null, Set.of("978-0-7564-0407-9"), null, true, false);
        EditionCandidate t = new EditionCandidate(2, "Other Title", List.of("Y"), null, null, Set.of("9780756404079"), null, false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).singleElement()
                .extracting(EditionMatch::confidence).isEqualTo(EditionMatch.Confidence.HIGH);
    }

    @Test
    void differentHardcoverBooksNeverMatch() {
        EditionCandidate a = new EditionCandidate(1, "Dune", List.of("Frank Herbert"), null, null, Set.of(), "100", true, false);
        EditionCandidate t = new EditionCandidate(2, "Dune", List.of("Frank Herbert"), null, null, Set.of(), "200", false, true);
        assertThat(EditionMatcher.match(List.of(a, t), Set.of())).isEmpty();
    }

    @Test
    void sameTitleDifferentAuthorIsNotSuggested() {
        assertThat(EditionMatcher.match(List.of(
                audio(1, "Emma", "Jane Austen"),
                ebook(2, "Emma", "Someone Else")), Set.of())).isEmpty();
    }

    @Test
    void authorNameOrderDoesNotMatter() {
        assertThat(EditionMatcher.match(List.of(
                audio(1, "American Gods", "Gaiman, Neil"),
                ebook(2, "American Gods", "Neil Gaiman")), Set.of())).hasSize(1);
    }

    @Test
    void booksWithBothEditionsAreSkipped() {
        EditionCandidate both = new EditionCandidate(1, "Dune", List.of("Frank Herbert"), null, null, Set.of(), null, true, true);
        assertThat(EditionMatcher.match(List.of(both, ebook(2, "Dune", "Frank Herbert")), Set.of())).isEmpty();
    }

    @Test
    void dismissedPairsAreSkipped() {
        assertThat(EditionMatcher.match(List.of(
                audio(1, "Dune", "Frank Herbert"),
                ebook(2, "Dune", "Frank Herbert")), Set.of(Set.of(1L, 2L)))).isEmpty();
    }

    @Test
    void twoEbooksForOneAudiobookAreAmbiguous() {
        List<EditionMatch> m = EditionMatcher.match(List.of(
                audio(1, "Dune", "Frank Herbert"),
                ebook(2, "Dune", "Frank Herbert"),
                ebook(3, "Dune", "Frank Herbert")), Set.of());
        assertThat(m).hasSize(2).allMatch(EditionMatch::ambiguous);
    }

    @Test
    void onlyTheBestConfidenceIsKeptPerAudiobook() {
        List<EditionMatch> m = EditionMatcher.match(List.of(
                audio(1, "Dune", "Frank Herbert"),
                ebook(2, "Dune", "Frank Herbert"),
                ebook(3, "Dune: Deluxe Edition", "Frank Herbert")), Set.of());
        assertThat(m).singleElement().satisfies(x -> {
            assertThat(x.ebookBookId()).isEqualTo(2);
            assertThat(x.ambiguous()).isFalse();
        });
    }

    @Test
    void normalisation() {
        assertThat(EditionMatcher.normalize("Les Misérables & Co.")).isEqualTo("les miserables and co");
        assertThat(EditionMatcher.coreTitle("The Way of Kings - Book One of the Stormlight Archive")).isEqualTo("way of kings");
        assertThat(EditionMatcher.fullTitle("Project Hail Mary [Dramatized]")).isEqualTo("project hail mary");
    }
}
