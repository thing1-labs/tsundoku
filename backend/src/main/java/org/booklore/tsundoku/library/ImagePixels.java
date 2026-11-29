package org.booklore.tsundoku.library;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

/**
 * How many pixels an image has, read from its header without decoding it. Image quality is judged
 * by pixels, never by file size: a lightly compressed JPEG is bigger on disk but not better
 * (hl-1gp, where five "smaller" fetched covers were in fact sharper).
 */
public final class ImagePixels {

    private ImagePixels() {
    }

    /** Width times height, or -1 when the data is not an image ImageIO can read. */
    public static long of(byte[] data) {
        if (data == null || data.length == 0) {
            return -1;
        }
        try (InputStream in = new ByteArrayInputStream(data)) {
            return of(in);
        } catch (IOException e) {
            return -1;
        }
    }

    public static long of(Path file) {
        if (file == null || !Files.isRegularFile(file)) {
            return -1;
        }
        try (InputStream in = Files.newInputStream(file)) {
            return of(in);
        } catch (IOException e) {
            return -1;
        }
    }

    private static long of(InputStream in) throws IOException {
        try (ImageInputStream iis = ImageIO.createImageInputStream(in)) {
            if (iis == null) {
                return -1;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                return -1;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                return (long) reader.getWidth(0) * reader.getHeight(0);
            } finally {
                reader.dispose();
            }
        }
    }
}
