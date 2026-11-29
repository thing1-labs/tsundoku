package org.booklore.tsundoku.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class IgnoredPathsTest {

    @TempDir
    Path root;

    @Test
    void calibreTrashIsIgnored() throws Exception {
        Path trashed = Files.createDirectories(root.resolve(".caltrash/b/123"));
        Path file = Files.createFile(trashed.resolve("book.epub"));
        assertThat(IgnoredPaths.isIgnored(root, trashed)).isTrue();
        assertThat(IgnoredPaths.isIgnored(root, file)).isTrue();
    }

    @Test
    void hiddenFileIsIgnored() throws Exception {
        Path dir = Files.createDirectories(root.resolve("Author/Book"));
        assertThat(IgnoredPaths.isIgnored(root, Files.createFile(dir.resolve(".partial.epub")))).isTrue();
    }

    @Test
    void ignoreFileHigherUpIsHonoured() throws Exception {
        Path series = Files.createDirectories(root.resolve("Skip me"));
        Files.createFile(series.resolve(".ignore"));
        Path book = Files.createDirectories(series.resolve("Book 1"));
        assertThat(IgnoredPaths.isIgnored(root, book)).isTrue();
        assertThat(IgnoredPaths.isIgnored(root, Files.createFile(book.resolve("b.epub")))).isTrue();
    }

    @Test
    void ordinaryBooksAreNotIgnored() throws Exception {
        Path book = Files.createDirectories(root.resolve("Matt Dinniman/A Parade of Horribles (1470)"));
        assertThat(IgnoredPaths.isIgnored(root, book)).isFalse();
        assertThat(IgnoredPaths.isIgnored(root, Files.createFile(book.resolve("a.epub")))).isFalse();
    }

    @Test
    void ignoreFileInTheLibraryRootDoesNotHideTheLibrary() throws Exception {
        Files.createFile(root.resolve(".ignore"));
        Path book = Files.createDirectories(root.resolve("Author/Book"));
        assertThat(IgnoredPaths.isIgnored(root, book)).isFalse();
    }

    @Test
    void libraryUnderAHiddenFolderStillWorks() throws Exception {
        Path lib = Files.createDirectories(root.resolve(".local/books"));
        Path book = Files.createDirectories(lib.resolve("Author/Book"));
        assertThat(IgnoredPaths.isIgnored(lib, book)).isFalse();
    }
}
