package org.booklore.tsundoku.library;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Which new files and folders the library watcher should leave alone.
 * <p>
 * A full scan already skips hidden folders and folders holding a {@code .ignore} file. The watcher
 * only looked for {@code .ignore} inside the event's own folder, so a book Calibre moved into its
 * trash ({@code .caltrash/b/123}) was imported again. This applies the scan's rules to every folder
 * between the library root and the new path.
 */
public final class IgnoredPaths {

    private IgnoredPaths() {
    }

    /**
     * @param root  the library folder the path belongs to
     * @param path  a new file or folder under {@code root}
     * @return true when any folder or name below {@code root} on the way to {@code path} is hidden
     *         (starts with ".") or holds a {@code .ignore} file
     */
    public static boolean isIgnored(Path root, Path path) {
        Path r = root.toAbsolutePath().normalize();
        Path p = path.toAbsolutePath().normalize();
        if (!p.startsWith(r) || p.equals(r)) {
            return false;
        }
        for (Path part : r.relativize(p)) {
            String name = part.toString();
            if (!name.isEmpty() && name.charAt(0) == '.') {
                return true;
            }
        }
        // Folders strictly below the root, down to the path itself when it is a folder.
        Path dir = Files.isDirectory(p) ? p : p.getParent();
        while (dir != null && !dir.equals(r) && dir.startsWith(r)) {
            if (Files.exists(dir.resolve(".ignore"))) {
                return true;
            }
            dir = dir.getParent();
        }
        return false;
    }
}
