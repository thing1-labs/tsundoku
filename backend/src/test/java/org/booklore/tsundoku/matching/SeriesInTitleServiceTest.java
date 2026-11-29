package org.booklore.tsundoku.matching;

import org.booklore.model.entity.BookMetadataEntity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SeriesInTitleServiceTest {

    private static BookMetadataEntity meta(String title, String series, Float number) {
        BookMetadataEntity m = new BookMetadataEntity();
        m.setTitle(title);
        m.setSeriesName(series);
        m.setSeriesNumber(number);
        return m;
    }

    @Test
    void plansTitleSeriesAndNumber() {
        var c = SeriesInTitleService.plan(meta("This Inevitable Ruin: Dungeon Crawler Carl Book 7", null, null)).orElseThrow();

        assertThat(c.newTitle()).isEqualTo("This Inevitable Ruin");
        assertThat(c.newSeries()).isEqualTo("Dungeon Crawler Carl");
        assertThat(c.newNumber()).isEqualTo(7f);
    }

    @Test
    void keepsTheBooksOwnSeriesAndNumber() {
        var c = SeriesInTitleService.plan(meta("The Atrocity Archives (Laundry Files Book 1)", "The Laundry Files", 1.5f)).orElseThrow();

        assertThat(c.newTitle()).isEqualTo("The Atrocity Archives");
        assertThat(c.newSeries()).isEqualTo("The Laundry Files");
        assertThat(c.newNumber()).isEqualTo(1.5f);
    }

    @Test
    void leavesABookWithAnotherSeriesAlone() {
        assertThat(SeriesInTitleService.plan(meta("Leviathan Wakes (The Expanse Book 1)", "Something Else", null))).isEmpty();
    }

    @Test
    void respectsLockedSeriesFields() {
        BookMetadataEntity nameLocked = meta("Leviathan Wakes (The Expanse Book 1)", null, null);
        nameLocked.setSeriesNameLocked(true);
        BookMetadataEntity numberLocked = meta("Leviathan Wakes (The Expanse Book 1)", "The Expanse", null);
        numberLocked.setSeriesNumberLocked(true);

        assertThat(SeriesInTitleService.plan(nameLocked)).isEmpty();
        assertThat(SeriesInTitleService.plan(numberLocked).orElseThrow().newNumber()).isNull();
    }

    @Test
    void aStaleNumberWithoutASeriesIsReplaced() {
        var c = SeriesInTitleService.plan(meta("Dreadgod: Cradle, Book 11", null, 1f)).orElseThrow();

        assertThat(c.newSeries()).isEqualTo("Cradle");
        assertThat(c.newNumber()).isEqualTo(11f);
    }

    @Test
    void anAuthorIsNeverTheTitle() {
        BookMetadataEntity m = meta("He Who Fights With Monsters 4 - Shirtaloon", "He Who Fights With Monsters", 4f);
        m.setAuthors(new java.util.ArrayList<>(List.of(org.booklore.model.entity.AuthorEntity.builder().name("Shirtaloon").build())));

        assertThat(SeriesInTitleService.plan(m)).isEmpty();
    }

    @Test
    void leavesAComicVolumeTitleInItsOwnSeriesAlone() {
        assertThat(SeriesInTitleService.plan(meta("Hellboy Vol. 5: Conqueror Worm", "Hellboy", 5f))).isEmpty();
    }

    @Test
    void leavesAFileNameTitleWithNoAuthorAlone() {
        BookMetadataEntity m = meta("The Umbrella Academy_ Dallas #5 - Gerard Way", null, null);

        assertThat(SeriesInTitleService.plan(m, "The Umbrella Academy_ Dallas #5 - Gerard Way.cbr")).isEmpty();
    }
}
