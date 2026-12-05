package org.booklore.tsundoku.library;

import org.booklore.exception.ApiError;
import org.booklore.model.entity.LibraryEntity;
import org.booklore.model.entity.LibraryPathEntity;
import org.booklore.model.enums.BookFileType;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * The same folder in two libraries lists every book twice (hl-67n.70). Allowed only when the libraries take
 * different formats, as with one library for the ebooks and one for the audiobooks of a folder.
 */
public final class FolderOverlap {

    private FolderOverlap() {
    }

    public static void check(Collection<String> folders, List<BookFileType> formats, Long libraryId, List<LibraryEntity> libraries) {
        for (LibraryEntity other : libraries) {
            if (Objects.equals(other.getId(), libraryId) || !shareFormats(formats, other.getAllowedFormats())) {
                continue;
            }
            for (LibraryPathEntity path : other.getLibraryPaths()) {
                for (String folder : folders) {
                    if (normal(folder).equals(normal(path.getPath()))) {
                        throw ApiError.GENERIC_BAD_REQUEST.createException("The folder " + folder
                                + " is already in the library '" + other.getName() + "'. Its books would appear twice.");
                    }
                }
            }
        }
    }

    private static boolean shareFormats(List<BookFileType> a, List<BookFileType> b) {
        return a == null || a.isEmpty() || b == null || b.isEmpty() || a.stream().anyMatch(b::contains);
    }

    private static Path normal(String path) {
        return Path.of(path).normalize();
    }
}
