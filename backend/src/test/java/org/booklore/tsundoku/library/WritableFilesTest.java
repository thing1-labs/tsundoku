package org.booklore.tsundoku.library;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class WritableFilesTest {

    @AfterEach
    void forget() {
        WritableFiles.forgetReports();
    }

    @Test
    void aFileInAWritableFolderMayBeWritten(@TempDir Path dir) throws Exception {
        Path book = Files.writeString(dir.resolve("book.epub"), "x");
        assertThat(WritableFiles.canWrite(book)).isTrue();
        assertThat(WritableFiles.canWrite(dir)).isTrue(); // an audiobook folder
    }

    @Test
    void aMissingFileIsLeftToTheWriterToReport(@TempDir Path dir) {
        assertThat(WritableFiles.canWrite(dir.resolve("gone.epub"))).isTrue();
        assertThat(WritableFiles.canWrite(null)).isFalse();
    }

    @Test
    void aFolderTsundokuMayNotWriteToIsSkipped(@TempDir Path dir) throws Exception {
        // root writes anywhere, so the permission check only means something for other users
        assumeFalse("root".equals(System.getProperty("user.name")));
        Path folder = Files.createDirectory(dir.resolve("library"));
        Path book = Files.writeString(folder.resolve("book.pdf"), "x");
        Files.setPosixFilePermissions(book, PosixFilePermissions.fromString("r--r--r--"));
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"));
        try {
            assertThat(WritableFiles.canWrite(book)).isFalse();
        } finally {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }
}
