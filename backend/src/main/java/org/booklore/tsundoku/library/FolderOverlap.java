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
 * The same folder in two libraries, or one inside the other, lists books twice (hl-67n.70, hl-67n.106.1.2). Allowed only when the libraries take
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
                    Path mine = normal(folder);
                    Path theirs = normal(path.getPath());
                    if (mine.equals(theirs)) {
                        throw ApiError.GENERIC_BAD_REQUEST.createException("The folder " + folder
                                + " is already in the library '" + other.getName() + "'. Its books would appear twice.");
                    }
                    // A scan walks every subfolder, so a folder inside another library's folder (or around it) lists
                    // the inner folder's books in both (hl-67n.106.1.2: Books at /books, Public domain at
                    // /books/public-domain). Path.startsWith compares whole names: /books/all2 is not inside /books/all.
                    if (mine.startsWith(theirs) || theirs.startsWith(mine)) {
                        throw ApiError.GENERIC_BAD_REQUEST.createException("The folder " + folder
                                + (mine.startsWith(theirs) ? " is inside " : " contains ") + path.getPath()
                                + ", a folder of the library '" + other.getName() + "'. The books in "
                                + (mine.startsWith(theirs) ? folder : path.getPath()) + " would appear twice.");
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
