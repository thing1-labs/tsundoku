package org.booklore.tsundoku.matching;

import org.booklore.model.dto.BookMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Real cases from the Dungeon Crawler Carl and Dominion of Blades audiobooks (hl-67n.33, 11-28). */
class AudiobookSeriesTest {

    private static final File ROOT = new File("/books/audiobooks/Matt Dinniman");

    /** What upstream's extractor makes of a file: album as title, track "1/1" as series number and total. */
    private static BookMetadata upstream(String album) {
        return BookMetadata.builder().title(album).authors(List.of("Matt Dinniman")).seriesNumber(1f).seriesTotal(1).build();
    }

    private static Map<String, String> tags(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    void libationTagsGiveTheSeriesAndTheAudibleId() {
        File f = new File(ROOT, "Dungeon Crawler Carl/Book 6 - The Eye of the Bedlam Bride/The Eye of the Bedlam Bride.m4b");

        BookMetadata m = AudiobookSeries.apply(upstream("The Eye of the Bedlam Bride"),
                tags("SERIES", "Dungeon Crawler Carl", "PART", "6", "AUDIBLE_ASIN", "B0CDXWSS5D",
                        "SUBTITLE", "Dungeon Crawler Carl, Book 6"), null, f);

        assertThat(m.getTitle()).isEqualTo("The Eye of the Bedlam Bride");
        assertThat(m.getSeriesName()).isEqualTo("Dungeon Crawler Carl");
        assertThat(m.getSeriesNumber()).isEqualTo(6f);
        assertThat(m.getSeriesTotal()).isNull();
        assertThat(m.getAudibleId()).isEqualTo("B0CDXWSS5D");
    }

    @Test
    void anAlbumThatStartsWithTheSeriesGivesSeriesAndTitle() {
        File f = new File(ROOT, "Dungeon Crawler Carl/Book 3 - The Dungeon Anarchist's Cookbook/The Dungeon Anarchist's Cookbook.m4b");

        BookMetadata m = AudiobookSeries.apply(upstream("Dungeon Crawler Carl, Book 3 - The Dungeon Anarchist's Cookbook"), tags(), null, f);

        assertThat(m.getTitle()).isEqualTo("The Dungeon Anarchist's Cookbook");
        assertThat(m.getSeriesName()).isEqualTo("Dungeon Crawler Carl");
        assertThat(m.getSeriesNumber()).isEqualTo(3f);
    }

    @Test
    void theTitleTagNamesTheSeriesWhenTheAlbumDoesNot() {
        BookMetadata m = AudiobookSeries.apply(upstream("The Hobgoblin Riot (Unabridged)"),
                tags(AudiobookSeries.TITLE_TAG, "The Hobgoblin Riot: Dominion of Blades, Book 2 (Unabridged)"), null,
                new File("/books/audiobooks/loose/The Hobgoblin Riot.m4b"));

        assertThat(m.getTitle()).isEqualTo("The Hobgoblin Riot");
        assertThat(m.getSeriesName()).isEqualTo("Dominion of Blades");
        assertThat(m.getSeriesNumber()).isEqualTo(2f);
    }

    @Test
    void theFoldersGiveTheSeriesWhenTheTagsDoNot() {
        File f = new File(ROOT, "Dominion of Blades/Book 1 - Dominion of Blades/Dominion of Blades.m4b");

        BookMetadata m = AudiobookSeries.apply(upstream("Dominion of Blades"), tags(), null, f);

        assertThat(m.getSeriesName()).isEqualTo("Dominion of Blades");
        assertThat(m.getSeriesNumber()).isEqualTo(1f);
    }

    @Test
    void aFolderNamedAfterTheAuthorIsNotASeries() {
        File f = new File("/books/audiobooks/Matt Dinniman/Book 1 - Something/Something.m4b");

        BookMetadata m = AudiobookSeries.apply(upstream("Something"), tags(), null, f);

        assertThat(m.getSeriesName()).isNull();
        assertThat(m.getSeriesNumber()).isNull();
    }

    @Test
    void aSingleFileTrackNumberIsNotASeriesNumber() {
        BookMetadata m = AudiobookSeries.apply(upstream("Project Hail Mary"), tags(), null,
                new File("/books/audiobooks/Andy Weir/Project Hail Mary/Project Hail Mary.m4b"));

        assertThat(m.getSeriesName()).isNull();
        assertThat(m.getSeriesNumber()).isNull();
        assertThat(m.getSeriesTotal()).isNull();
    }

    @Test
    void upstreamsGroupingAndTrackConventionStillWorks() {
        BookMetadata in = BookMetadata.builder().title("Prisoner of Azkaban").seriesNumber(3f).seriesTotal(7).build();

        BookMetadata m = AudiobookSeries.apply(in, tags(), "Harry Potter", new File("/books/a/x.m4b"));

        assertThat(m.getSeriesName()).isEqualTo("Harry Potter");
        assertThat(m.getSeriesNumber()).isEqualTo(3f);
        assertThat(m.getSeriesTotal()).isEqualTo(7);
    }

    @Test
    void aNumberInsideATitleIsNotASeries() {
        assertThat(AudiobookSeries.parseTitle("Fahrenheit 451: A Novel")).isNull();
        assertThat(AudiobookSeries.parseTitle("2001: A Space Odyssey")).isNull();
        assertThat(AudiobookSeries.parseTitle("Catch-22")).isNull();
    }

    @Test
    void theSortAlbumFormIsRead() {
        AudiobookSeries.Parsed p = AudiobookSeries.parseTitle("Dungeon Crawler Carl 6 - The Eye of the Bedlam Bride");

        assertThat(p).isNotNull();
        assertThat(p.series()).isEqualTo("Dungeon Crawler Carl");
        assertThat(p.number()).isEqualTo(6f);
        assertThat(p.title()).isEqualTo("The Eye of the Bedlam Bride");
    }

    @Test
    void anExistingAudibleIdIsKept() {
        BookMetadata in = BookMetadata.builder().title("X").audibleId("B000LOCKED").build();

        assertThat(AudiobookSeries.apply(in, tags("AUDIBLE_ASIN", "B0CDXWSS5D"), null, new File("/a/b/c.m4b")).getAudibleId())
                .isEqualTo("B000LOCKED");
    }

    /**
     * jaudiotagger drops com.pilabor.tone freeform atoms (checked 11-28 against the real Bedlam Bride
     * m4b), so the tone tags come from ffprobe. A stand-in ffprobe prints what the real one printed.
     */
    @Test
    void toneTagsTheTaggerLibraryCannotSeeComeFromFfprobe(@TempDir Path dir) throws Exception {
        Path ffprobe = dir.resolve("ffprobe");
        Files.writeString(ffprobe, """
                #!/bin/sh
                cat <<'JSON'
                {"format": {"tags": {"title": "The Eye of the Bedlam Bride", "AUDIBLE_ASIN": "B0CDXWSS5D",
                 "SERIES": "Dungeon Crawler Carl", "PART": "6", "SUBTITLE": "Dungeon Crawler Carl, Book 6"}}}
                JSON
                """);
        Files.setPosixFilePermissions(ffprobe, PosixFilePermissions.fromString("rwx------"));
        File f = new File("/nowhere/The Eye of the Bedlam Bride.m4b");

        assertThat(AudiobookSeries.ffprobeTags(ffprobe, f))
                .containsEntry("AUDIBLE_ASIN", "B0CDXWSS5D").containsEntry("SERIES", "Dungeon Crawler Carl")
                .containsEntry("PART", "6").doesNotContainKey("TITLE");

        BookMetadata m = AudiobookSeries.apply(upstream("The Eye of the Bedlam Bride"), null, f, ffprobe);
        assertThat(m.getSeriesName()).isEqualTo("Dungeon Crawler Carl");
        assertThat(m.getSeriesNumber()).isEqualTo(6f);
        assertThat(m.getAudibleId()).isEqualTo("B0CDXWSS5D");
    }

    @Test
    void aBrokenOrMissingFfprobeChangesNothing(@TempDir Path dir) {
        assertThat(AudiobookSeries.ffprobeTags(dir.resolve("no-such-ffprobe"), new File("/x.m4b"))).isEmpty();
    }
}
