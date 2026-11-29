package org.booklore.tsundoku.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CalibreDataFolderTest {

    @Test
    void aCalibreBooksDataFolderAndItsFilesAreSkipped(@TempDir Path root) throws IOException {
        Path book = Files.createDirectories(root.resolve("Gene Wolfe/Pirate Freedom (751)"));
        Files.writeString(book.resolve("metadata.opf"), "<package/>");
        Path data = Files.createDirectories(book.resolve("data"));
        Path copy = Files.writeString(data.resolve("Pirate Freedom - Wolfe, Gene.epub"), "x");
        Path format = Files.writeString(book.resolve("Pirate Freedom - Gene Wolfe.epub"), "x");

        assertThat(CalibreDataFolder.contains(data)).isTrue();
        assertThat(CalibreDataFolder.contains(copy)).isTrue();
        assertThat(CalibreDataFolder.contains(format)).isFalse();
        assertThat(CalibreDataFolder.contains(book)).isFalse();
    }

    @Test
    void aBookFolderWithANamedOpfCountsToo(@TempDir Path root) throws IOException {
        Path book = Files.createDirectories(root.resolve("Gene Wolfe/Home Fires (741)"));
        Files.writeString(book.resolve("Home Fires - Gene Wolfe.opf"), "<package/>");
        Path copy = Files.writeString(Files.createDirectories(book.resolve("data")).resolve("Home Fires - Wolfe, Gene.epub"), "x");

        assertThat(CalibreDataFolder.contains(copy)).isTrue();
    }

    @Test
    void aDataFolderOutsideACalibreBookIsScanned(@TempDir Path root) throws IOException {
        Path data = Files.createDirectories(root.resolve("Some Author/data"));
        Path book = Files.writeString(data.resolve("A Book.epub"), "x");

        assertThat(CalibreDataFolder.contains(book)).isFalse();
    }
}
