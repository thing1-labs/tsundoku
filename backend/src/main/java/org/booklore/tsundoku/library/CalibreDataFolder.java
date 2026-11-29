package org.booklore.tsundoku.library;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Calibre keeps "extra data files" in a {@code data/} folder inside a book's folder: attached to the
 * book, not one of its formats, and never shown as a book by Calibre. Scanned as books they turned
 * into 17 duplicates on dev (15 Gene Wolfe titles as "Title - Wolfe, Gene.epub", hl-67n.38).
 * A book folder is one with an OPF beside the formats ({@code metadata.opf}, or "Title -
 * Author.opf" as in the Gene Wolfe folders); a {@code data} folder elsewhere is left alone.
 */
public final class CalibreDataFolder {

    private CalibreDataFolder() {
    }

    /** True for a Calibre book's data folder, or anything inside one. */
    public static boolean contains(Path path) {
        for (Path p = path; p != null; p = p.getParent()) {
            Path name = p.getFileName();
            if (name != null && name.toString().equals("data") && p.getParent() != null
                    && hasOpf(p.getParent())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasOpf(Path dir) {
        try (DirectoryStream<Path> opfs = Files.newDirectoryStream(dir, "*.opf")) {
            return opfs.iterator().hasNext();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
