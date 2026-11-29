package org.booklore.tsundoku.matching;

import org.booklore.model.dto.Book;
import org.booklore.model.dto.BookMetadata;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.model.enums.MetadataProvider;
import org.booklore.service.metadata.extractor.MetadataExtractorFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Cases from the dev library, 11-28 (hl-67n.45): records that already held a wrong match. */
class FileIdentityTest {

    private static BookMetadata goodreads(String title, String... authors) {
        return BookMetadata.builder().provider(MetadataProvider.GoodReads).goodreadsId("1").title(title).authors(List.of(authors)).build();
    }

    private static Book book(BookMetadata record, FileIdentity file) {
        Book b = Book.builder().id(20L).metadata(record).build();
        b.setFileIdentity(file);
        return b;
    }

    @Test
    void aRecordAlreadyChangedByAWrongMatchNoLongerVouchesForTheNextOne() {
        // "Change Agent" by Daniel Suarez had become "Charlie Wilson's War" with Suarez and George Crile
        BookMetadata record = BookMetadata.builder().title("Charlie Wilson's War").authors(List.of("Daniel Suarez", "George Crile")).build();
        BookMetadata wrong = goodreads("Charlie Wilson's War", "George Crile");

        assertThat(MatchRefresh.isPlausible(book(record, null), wrong)).as("without the file, as before").isTrue();
        assertThat(MatchRefresh.isPlausible(book(record, new FileIdentity("Change Agent", List.of("Daniel Suarez"))), wrong)).isFalse();
    }

    @Test
    void aSummaryIsRefusedEvenWhenTheRecordAlreadyCarriesTheSummarysTitle() {
        BookMetadata record = BookMetadata.builder().title("SUMMARY OF CRITICAL MASS - A Guide To Daniel Suarez's Book")
                .authors(List.of("Daniel Suarez", "Donald McCarthy")).build();
        BookMetadata summary = goodreads("SUMMARY OF CRITICAL MASS - A Guide To Daniel Suarez's Book", "Donald McCarthy", "Daniel Suarez");
        FileIdentity file = new FileIdentity("Critical Mass (A Delta-v Novel)", List.of("Daniel Suarez"));

        assertThat(MatchRefresh.isPlausible(book(record, file), summary)).isFalse();
        assertThat(MatchRefresh.isPlausible(book(record, file), goodreads("SUMMARY OF CRITICAL MASS - A Guide To Daniel Suarez's Book", "Daniel Suarez")))
                .as("a summary is refused whoever it names").isFalse();
    }

    @Test
    void theRightBookStillMatches() {
        FileIdentity file = new FileIdentity("Believe Me", List.of("Eddie Izzard"));
        BookMetadata record = BookMetadata.builder().title("Believe Me").authors(List.of("Eddie Izzard", "Tahereh Mafi")).build();

        assertThat(MatchRefresh.isPlausible(book(record, file), goodreads("Believe Me: A Memoir of Love, Death, and Jazz Chickens", "Eddie Izzard"))).isTrue();
        assertThat(MatchRefresh.isPlausible(book(record, file), goodreads("Believe Me", "Tahereh Mafi"))).isFalse();
    }

    @Test
    void aFileThatNamesNoRealAuthorDoesNotBlockAMatch() {
        BookMetadata record = BookMetadata.builder().title("The Fifth Season").authors(List.of("N. K. Jemisin")).build();

        assertThat(MatchRefresh.isPlausible(book(record, new FileIdentity("The Fifth Season", List.of("Unknown"))), goodreads("The Fifth Season", "N.K. Jemisin"))).isTrue();
        assertThat(MatchRefresh.isPlausible(book(record, new FileIdentity(null, null)), goodreads("The Fifth Season", "N.K. Jemisin"))).isTrue();
    }

    @Test
    void theBookTheUserPinnedWinsOverTheFile() {
        BookMetadata record = BookMetadata.builder().title("Believe Me").goodreadsId("1").goodreadsIdLocked(true).build();

        assertThat(MatchRefresh.isPlausible(book(record, new FileIdentity("Believe Me", List.of("Eddie Izzard"))), goodreads("Believe Me", "Tahereh Mafi"))).isTrue();
    }

    @Test
    void readsTheEpubBeforeOtherEbooksAndNeverAPdf(@TempDir Path dir) throws Exception {
        Path epub = java.nio.file.Files.writeString(dir.resolve("b.epub"), "x");
        Path mobi = java.nio.file.Files.writeString(dir.resolve("b.mobi"), "x");
        BookEntity entity = entity(file(1L, BookFileType.PDF, dir, "b.pdf"), file(2L, BookFileType.MOBI, dir, mobi.getFileName().toString()),
                file(3L, BookFileType.EPUB, dir, epub.getFileName().toString()));
        MetadataExtractorFactory extractors = mock(MetadataExtractorFactory.class);
        when(extractors.extractMetadata(eq(BookFileType.EPUB), any(File.class)))
                .thenReturn(BookMetadata.builder().title("Change Agent").authors(List.of("Daniel Suarez")).build());

        FileIdentity id = FileIdentity.of(entity, extractors);

        assertThat(id).isEqualTo(new FileIdentity("Change Agent", List.of("Daniel Suarez")));
        verify(extractors, never()).extractMetadata(eq(BookFileType.PDF), any(File.class));
    }

    @Test
    void noIdentityForAPdfOnlyBookAMissingFileOrABrokenOne(@TempDir Path dir) throws Exception {
        MetadataExtractorFactory extractors = mock(MetadataExtractorFactory.class);
        assertThat(FileIdentity.of(entity(file(1L, BookFileType.PDF, dir, "b.pdf")), extractors)).isNull();
        assertThat(FileIdentity.of(entity(file(2L, BookFileType.EPUB, dir, "missing.epub")), extractors)).isNull();

        java.nio.file.Files.writeString(dir.resolve("html.epub"), "<!DOCTYPE html>"); // Killing Gravity on dev
        when(extractors.extractMetadata(eq(BookFileType.EPUB), any(File.class))).thenThrow(new RuntimeException("not a zip"));
        assertThat(FileIdentity.of(entity(file(3L, BookFileType.EPUB, dir, "html.epub")), extractors)).isNull();
        assertThat(FileIdentity.of(entity(file(3L, BookFileType.EPUB, dir, "html.epub")), null)).isNull();
    }

    private static BookEntity entity(BookFileEntity... files) {
        BookEntity e = new BookEntity();
        e.setId(20L);
        e.setBookFiles(new java.util.LinkedHashSet<>(List.of(files)));
        return e;
    }

    private static BookFileEntity file(long id, BookFileType type, Path dir, String name) {
        BookFileEntity f = mock(BookFileEntity.class);
        when(f.getId()).thenReturn(id);
        when(f.getBookType()).thenReturn(type);
        when(f.getFullFilePath()).thenReturn(dir.resolve(name));
        return f;
    }
}
