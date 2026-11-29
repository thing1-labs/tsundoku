package org.booklore.tsundoku.library;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ImagePixelsTest {

    @Test
    void countsPixelsNotBytes(@TempDir Path dir) throws IOException {
        // hl-1gp: a big file is not a sharp image
        byte[] small = jpeg(750, 1200, 1.0f);
        byte[] large = jpeg(994, 1500, 0.3f);

        assertThat(ImagePixels.of(small)).isEqualTo(750L * 1200);
        assertThat(ImagePixels.of(Files.write(dir.resolve("c.jpg"), large))).isEqualTo(994L * 1500);
    }

    @Test
    void notAnImageIsMinusOne(@TempDir Path dir) throws IOException {
        assertThat(ImagePixels.of("not an image".getBytes(StandardCharsets.UTF_8))).isEqualTo(-1);
        assertThat(ImagePixels.of((byte[]) null)).isEqualTo(-1);
        assertThat(ImagePixels.of(dir.resolve("missing.jpg"))).isEqualTo(-1);
    }

    private static byte[] jpeg(int w, int h, float quality) throws IOException {
        var writer = ImageIO.getImageWritersByFormatName("jpg").next();
        var params = writer.getDefaultWriteParam();
        params.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
        params.setCompressionQuality(quality);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.write(null, new javax.imageio.IIOImage(new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB), null, null), params);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
