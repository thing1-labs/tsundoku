package org.booklore.tsundoku.matching;

import org.booklore.model.dto.BookMetadata;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Titles from Jarod's dev library, 11-28 (hl-67n.33). */
class SeriesInTitleTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            Leviathan Wakes (The Expanse Book 1)                               | Leviathan Wakes                            | The Expanse             | 1
            Words of Radiance (The Stormlight Archive, Book 2)                 | Words of Radiance                          | The Stormlight Archive  | 2
            Arctic Incident, The (Artemis Fowl, Book 2)                        | Arctic Incident, The                       | Artemis Fowl            | 2
            Freedom (TM) (Daemon Book 2)                                       | Freedom (TM)                               | Daemon                  | 2
            Shift Omnibus Edition (Shift 1-3) (Silo series Book 2)            | Shift Omnibus Edition (Shift 1-3)          | Silo                    | 2
            Mercury Begins (Mercury Series Book 0)                             | Mercury Begins                             | Mercury                 | 0
            Hunted (A Seventeen Series Novel Book 1)                           | Hunted                                     | Seventeen               | 1
            Altered Carbon (Takeshi Kovacs Novels Book 1)                      | Altered Carbon                             | Takeshi Kovacs          | 1
            Graveyard Shift (Lana Harvey, Reapers Inc. Book 1)                | Graveyard Shift                            | Lana Harvey, Reapers Inc. | 1
            Between Mountain and Sea: Paradisi Chronicles (Caelestis Series Book 1) | Between Mountain and Sea: Paradisi Chronicles | Caelestis   | 1
            The Year’s Best Science Fiction & Fantasy, 2017 Edition (The Year's Best Science Fiction & Fantasy, #9) | The Year’s Best Science Fiction & Fantasy, 2017 Edition | The Year's Best Science Fiction & Fantasy | 9
            The Dungeon Anarchist’s Cookbook: Dungeon Crawler Carl, Book III   | The Dungeon Anarchist’s Cookbook           | Dungeon Crawler Carl    | 3
            This Inevitable Ruin: Dungeon Crawler Carl Book 7                  | This Inevitable Ruin                       | Dungeon Crawler Carl    | 7
            Dreadgod: Cradle, Book 11                                          | Dreadgod                                   | Cradle                  | 11
            He Who Fights with Monsters: A LitRPG Adventure: He Who Fights with Monsters, Book 1 | He Who Fights with Monsters: A LitRPG Adventure | He Who Fights with Monsters | 1
            "Dungeon Crawler Carl, Book 3 - The Dungeon Anarchist's Cookbook" | The Dungeon Anarchist's Cookbook           | Dungeon Crawler Carl    | 3
            Dungeon Crawler Carl 6 - The Eye of the Bedlam Bride               | The Eye of the Bedlam Bride                | Dungeon Crawler Carl    | 6
            """)
    void takesTheSeriesOutOfTheTitle(String title, String expectedTitle, String series, float number) {
        SeriesInTitle.Parsed p = SeriesInTitle.parse(title).orElseThrow();

        assertThat(p.title()).isEqualTo(expectedTitle);
        assertThat(p.series()).isEqualTo(series);
        assertThat(p.number()).isEqualTo(number);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "Adventure Time #12",
            "Giant Robot Hellboy #1",
            "Arduino Project Handbook, Volume 2",
            "Weird Heroes, Volume 1",
            "Drifters' Alliance, Book 1",
            "The Sanctuary Series: An Epic Fantasy Adventure (Books 1-3 Box Set)",
            "The Final Formula Collection (An Urban Fantasy Boxed Set | Contains Books 1, 1.5, and 2 of the Final Formula Series)",
            "Seed to Harvest: The Complete Patternist Series (The Patternist Series)",
            "The Unofficial Harry Potter Cookbook Presents: A Magical Christmas Menu Sample (Unofficial Cookbook)",
            "Fahrenheit 451: A Novel",
            "2001: A Space Odyssey",
            "Henry V - A Play",
            "Catch-22",
            "Leviathan Wakes",
            "A Song of Ice and Fire"
    })
    void leavesOtherTitlesAlone(String title) {
        assertThat(SeriesInTitle.parse(title)).isEmpty();
    }

    @Test
    void fillsTheSeriesOnlyWhenTheBookHasNone() {
        BookMetadata none = BookMetadata.builder().title("Leviathan Wakes (The Expanse Book 1)").build();
        BookMetadata same = BookMetadata.builder().title("Leviathan Wakes (The Expanse Book 1)").seriesName("Expanse").build();
        BookMetadata other = BookMetadata.builder().title("Leviathan Wakes (The Expanse Book 1)").seriesName("Something Else").seriesNumber(4f).build();

        assertThat(SeriesInTitle.apply(none)).extracting(BookMetadata::getTitle, BookMetadata::getSeriesName, BookMetadata::getSeriesNumber)
                .containsExactly("Leviathan Wakes", "The Expanse", 1f);
        assertThat(SeriesInTitle.apply(same)).extracting(BookMetadata::getTitle, BookMetadata::getSeriesName, BookMetadata::getSeriesNumber)
                .containsExactly("Leviathan Wakes", "Expanse", 1f);
        assertThat(SeriesInTitle.apply(other)).isSameAs(other);
    }

    @Test
    void anAuthorIsNeverTheTitle() {
        assertThat(SeriesInTitle.parse("The Umbrella Academy_ Dallas #5 - Gerard Way", List.of("Gerard Way"))).isEmpty();
        assertThat(SeriesInTitle.parse("He Who Fights With Monsters 4 - Shirtaloon", List.of("Shirtaloon"))).isEmpty();
        assertThat(SeriesInTitle.parse("Leviathan Wakes (The Expanse Book 1)", List.of("James S. A. Corey"))).isPresent();
    }

    @Test
    void aTrailingDashIsNotPartOfTheSeries() {
        assertThat(SeriesInTitle.parse("Valerian & Laureline - Volume 1 - The City of Shifting Waters").orElseThrow().series())
                .isEqualTo("Valerian & Laureline");
    }

    @Test
    void aNumberWithoutASeriesIsReplaced() {
        BookMetadata stale = BookMetadata.builder().title("Dreadgod: Cradle, Book 11").seriesNumber(1f).build();

        assertThat(SeriesInTitle.apply(stale)).extracting(BookMetadata::getSeriesName, BookMetadata::getSeriesNumber)
                .containsExactly("Cradle", 11f);
    }

    @Test
    void aComicVolumeTitleIsKeptWhenTheBookHasThatSeries() {
        BookMetadata hellboy = BookMetadata.builder().title("Hellboy Vol. 5: Conqueror Worm").seriesName("Hellboy").seriesNumber(5f).build();
        BookMetadata bprd = BookMetadata.builder().title("B.P.R.D. Volume 9 - 1946").seriesName("B.P.R.D.").build();

        assertThat(SeriesInTitle.apply(hellboy)).isSameAs(hellboy);
        assertThat(SeriesInTitle.apply(bprd)).isSameAs(bprd);
    }

    @Test
    void aComicVolumeTitleIsKeptWhenTheBookHasNoSeriesToo() {
        BookMetadata sandman = BookMetadata.builder()
                .title("Sandman Vol. 3: Dream Country - 30th Anniversary Edition (The Sandman)").build();

        assertThat(SeriesInTitle.apply(sandman)).isSameAs(sandman);
    }

    @Test
    void aFileNameTitleWithNoAuthorIsLeftAlone() {
        BookMetadata umbrella = BookMetadata.builder().title("The Umbrella Academy_ Dallas #5 - Gerard Way").build();
        BookMetadata hwfwm = BookMetadata.builder().title("He Who Fights With Monsters 4 - Shirtaloon").build();

        assertThat(SeriesInTitle.apply(umbrella, "The Umbrella Academy_ Dallas #5 - Gerard Way.cbr")).isSameAs(umbrella);
        assertThat(SeriesInTitle.apply(hwfwm, "He Who Fights With Monsters 4 - Shirtaloon.cbr")).isSameAs(hwfwm);
    }

    @Test
    void aFileNameTitleIsStillParsedWhenTheAuthorIsKnownOrTheTitleIsNotTheFileName() {
        BookMetadata named = BookMetadata.builder().title("Leviathan Wakes (The Expanse Book 1)")
                .authors(java.util.List.of("James S. A. Corey")).build();
        BookMetadata fromEpub = BookMetadata.builder().title("Leviathan Wakes (The Expanse Book 1)").build();

        assertThat(SeriesInTitle.apply(named, "Leviathan Wakes (The Expanse Book 1).epub").getTitle()).isEqualTo("Leviathan Wakes");
        assertThat(SeriesInTitle.apply(fromEpub, "leviathan-wakes.epub").getTitle()).isEqualTo("Leviathan Wakes");
    }
}
