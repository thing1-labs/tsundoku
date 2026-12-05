package org.booklore.tsundoku.library;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether Tsundoku may write into a book file at all (hl-67n.32). Libraries are mounted
 * read-only by default (the install kit and the maintainers' own instances), and upstream's metadata
 * writers only find out after preparing the change: a refresh of 1,279 files spent ten minutes
 * building EPUB and PDF rewrites it could not save. Asked once per file, before any of that.
 *
 * <p>Static, so upstream classes need no new constructor argument. One log line per mount or
 * folder, not one per book.
 */
@Slf4j
public final class WritableFiles {

    private static final int MAX_REPORTED = 1000;
    private static final Set<String> reported = ConcurrentHashMap.newKeySet();

    private WritableFiles() {
    }

    public static boolean canWrite(Path file) {
        if (file == null) {
            return false;
        }
        Path folder = Files.isDirectory(file) ? file : file.getParent();
        try {
            FileStore store = Files.getFileStore(file);
            if (store.isReadOnly()) {
                report("mount " + store, "is mounted read-only; metadata is not written into its files");
                return false;
            }
        } catch (IOException e) {
            return true; // cannot tell; the writer reports its own failure
        }
        boolean ok = Files.isWritable(file) && (folder == null || Files.isWritable(folder));
        if (!ok) {
            report("folder " + folder, "is not writable for Tsundoku; metadata is not written into its files");
        }
        return ok;
    }

    private static void report(String what, String why) {
        if (reported.size() < MAX_REPORTED && reported.add(what)) {
            log.info("{} {}", what, why);
        }
    }

    static void forgetReports() {
        reported.clear();
    }
}
