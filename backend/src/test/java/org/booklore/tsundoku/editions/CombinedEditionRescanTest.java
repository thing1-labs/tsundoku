package org.booklore.tsundoku.editions;

import org.booklore.model.dto.settings.LibraryFile;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.entity.LibraryEntity;
import org.booklore.model.entity.LibraryPathEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.service.library.LibraryFileHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A combined book keeps its ebook under one library folder and its audiobook under another.
 * A rescan must see both files as already known: not new, not deleted.
 */
class CombinedEditionRescanTest {

    private final LibraryFileHelper helper = new LibraryFileHelper();

    private LibraryEntity library;
    private LibraryPathEntity calibre;
    private LibraryPathEntity audiobooks;
    private BookEntity book;
    private BookFileEntity epub;
    private BookFileEntity audio;

    @BeforeEach
    void setUp() {
        library = new LibraryEntity();
        library.setId(2L);
        library.setFormatPriority(new ArrayList<>(List.of(BookFileType.EPUB, BookFileType.AUDIOBOOK)));
        calibre = LibraryPathEntity.builder().id(1L).library(library).path("/books/calibre").build();
        audiobooks = LibraryPathEntity.builder().id(2L).library(library).path("/books/audiobooks").build();

        book = new BookEntity();
        book.setId(10L);
        book.setLibrary(library);
        book.setLibraryPath(calibre);

        // The audiobook was imported first, so it has the lower id.
        audio = BookFileEntity.builder().id(1L).book(book).libraryPath(audiobooks)
                .fileSubPath("Matt Dinniman/Dungeon Crawler Carl").fileName("Book 8 - A Parade of Horribles")
                .bookType(BookFileType.AUDIOBOOK).isBookFormat(true).folderBased(true).build();
        epub = BookFileEntity.builder().id(2L).book(book)
                .fileSubPath("Matt Dinniman/A Parade of Horribles (1470)").fileName("A Parade of Horribles - Matt Dinniman.epub")
                .bookType(BookFileType.EPUB).isBookFormat(true).build();
        book.setBookFiles(new HashSet<>(List.of(audio, epub)));
    }

    private List<LibraryFile> filesOnDisk() {
        return List.of(
                LibraryFile.builder().libraryEntity(library).libraryPathEntity(calibre)
                        .fileSubPath(epub.getFileSubPath()).fileName(epub.getFileName()).bookFileType(BookFileType.EPUB).build(),
                LibraryFile.builder().libraryEntity(library).libraryPathEntity(audiobooks)
                        .fileSubPath(audio.getFileSubPath()).fileName(audio.getFileName()).bookFileType(BookFileType.AUDIOBOOK)
                        .folderBased(true).build());
    }

    @Test
    void ebookStaysPrimaryAndPathsResolveToTheirOwnFolders() {
        assertThat(book.getPrimaryBookFile()).isSameAs(epub);
        assertThat(epub.getFullFilePath()).isEqualTo(Paths.get("/books/calibre/Matt Dinniman/A Parade of Horribles (1470)/A Parade of Horribles - Matt Dinniman.epub"));
        assertThat(audio.getFullFilePath()).isEqualTo(Paths.get("/books/audiobooks/Matt Dinniman/Dungeon Crawler Carl/Book 8 - A Parade of Horribles"));
    }

    @Test
    void rescanFindsNothingNew() {
        assertThat(helper.detectNewBookPaths(filesOnDisk(), List.of(book), List.of(audio))).isEmpty();
    }

    @Test
    void rescanDeletesNothing() {
        assertThat(helper.detectDeletedBookIds(filesOnDisk(), List.of(book))).isEmpty();
        assertThat(helper.detectDeletedAdditionalFiles(filesOnDisk(), List.of(audio))).isEmpty();
    }

    @Test
    void removedAudiobookFolderIsNoticed() {
        List<LibraryFile> onlyEbook = filesOnDisk().subList(0, 1);
        assertThat(helper.detectDeletedAdditionalFiles(onlyEbook, List.of(audio))).containsExactly(1L);
        assertThat(helper.detectDeletedBookIds(onlyEbook, List.of(book))).isEmpty();
    }
}
