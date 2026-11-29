package org.booklore.service.metadata.writer;

import org.booklore.service.appsettings.AppSettingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Tsundoku, hl-67n.42: writing into a user's files never loses what was there. */
class TsundokuFileSafetyTest {

    @Test
    void anEpubIsReplacedInOneStep(@TempDir Path dir) throws IOException {
        Path book = Files.writeString(dir.resolve("book.epub"), "old");
        Path copy = Files.writeString(dir.resolve("book.epub.tmp"), "new");

        EpubMetadataWriter.replaceWith(copy, book);

        assertThat(Files.readString(book)).isEqualTo("new");
        assertThat(copy).doesNotExist();
    }

    @Test
    void whenTheNewCopyIsMissingTheBookStays(@TempDir Path dir) throws IOException {
        // upstream deleted the book first, then failed to rename the copy into place
        Path book = Files.writeString(dir.resolve("book.epub"), "old");

        assertThatThrownBy(() -> EpubMetadataWriter.replaceWith(dir.resolve("book.epub.tmp"), book))
                .isInstanceOf(NoSuchFileException.class);
        assertThat(Files.readString(book)).isEqualTo("old");
    }

    private final AudiobookMetadataWriter audiobooks = new AudiobookMetadataWriter(mock(AppSettingService.class));

    @Test
    void folderArtIsNeverDeleted(@TempDir Path dir) throws IOException {
        Path folderArt = Files.write(dir.resolve("folder.jpg"), jpeg(100, 100));

        audiobooks.saveCoverToFolder(dir, jpeg(600, 600));

        assertThat(folderArt).exists();
        assertThat(dir.resolve("cover.jpg")).exists();
    }

    @Test
    void aSharperExistingCoverIsKept(@TempDir Path dir) throws IOException {
        byte[] mine = jpeg(1000, 1500);
        Files.write(dir.resolve("folder.jpg"), mine);

        audiobooks.saveCoverToFolder(dir, jpeg(300, 450));

        assertThat(dir.resolve("cover.jpg")).doesNotExist();
        assertThat(Files.readAllBytes(dir.resolve("folder.jpg"))).isEqualTo(mine);
    }

    @Test
    void aSmallerCoverIsReplacedAndOlderCoverNamesGo(@TempDir Path dir) throws IOException {
        Files.write(dir.resolve("cover.jpg"), jpeg(98, 148));
        byte[] better = png(994, 1500);

        audiobooks.saveCoverToFolder(dir, better);

        assertThat(Files.readAllBytes(dir.resolve("cover.png"))).isEqualTo(better);
        assertThat(dir.resolve("cover.jpg")).doesNotExist();
        try (var files = Files.list(dir)) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactly("cover.png");
        }
    }

    static byte[] jpeg(int w, int h) throws IOException {
        return image(w, h, "jpg");
    }

    static byte[] png(int w, int h) throws IOException {
        return image(w, h, "png");
    }

    private static byte[] image(int w, int h, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }
}
