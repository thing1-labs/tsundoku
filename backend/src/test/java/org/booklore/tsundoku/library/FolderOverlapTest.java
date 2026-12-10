package org.booklore.tsundoku.library;

import org.booklore.model.entity.LibraryEntity;
import org.booklore.model.entity.LibraryPathEntity;
import org.booklore.model.enums.BookFileType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FolderOverlapTest {

    private static LibraryEntity library(long id, String path, BookFileType... formats) {
        return LibraryEntity.builder().id(id).name("Books")
                .libraryPaths(List.of(LibraryPathEntity.builder().path(path).build()))
                .allowedFormats(List.of(formats)).build();
    }

    @Test
    void theSameFolderInAnotherLibraryIsRefused() {
        List<LibraryEntity> all = List.of(library(1, "/books/all"));
        assertThatThrownBy(() -> FolderOverlap.check(List.of("/books/all/"), List.of(), null, all))
                .hasMessageContaining("Books");
        assertThatThrownBy(() -> FolderOverlap.check(List.of("/books/./all"), List.of(BookFileType.EPUB), 2L, all))
                .hasMessageContaining("twice");
    }

    @Test
    void aFolderInsideOrAroundAnotherLibrarysFolderIsRefused() {
        List<LibraryEntity> pd = List.of(library(2, "/books/public-domain"));
        assertThatThrownBy(() -> FolderOverlap.check(List.of("/books"), List.of(), null, pd))
                .hasMessageContaining("contains /books/public-domain").hasMessageContaining("twice");
        List<LibraryEntity> all = List.of(library(1, "/books"));
        assertThatThrownBy(() -> FolderOverlap.check(List.of("/books/public-domain/"), List.of(), null, all))
                .hasMessageContaining("is inside /books");
    }

    @Test
    void nestedFoldersOfTheSameLibraryOrOtherFormatsAreFine() {
        List<LibraryEntity> all = List.of(library(1, "/books", BookFileType.EPUB));
        assertThatCode(() -> {
            FolderOverlap.check(List.of("/books/audiobooks"), List.of(), 1L, all);
            FolderOverlap.check(List.of("/books/audiobooks"), List.of(BookFileType.AUDIOBOOK), null, all);
        }).doesNotThrowAnyException();
    }

    @Test
    void otherFoldersTheLibraryItselfAndOtherFormatsAreFine() {
        List<LibraryEntity> all = List.of(library(1, "/books/all", BookFileType.EPUB));
        assertThatCode(() -> {
            FolderOverlap.check(List.of("/books/all2"), List.of(), null, all);
            FolderOverlap.check(List.of("/books/all"), List.of(), 1L, all);
            FolderOverlap.check(List.of("/books/all"), List.of(BookFileType.AUDIOBOOK), null, all);
        }).doesNotThrowAnyException();
    }
}
