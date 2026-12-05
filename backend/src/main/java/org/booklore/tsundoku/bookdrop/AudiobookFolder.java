package org.booklore.tsundoku.bookdrop;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.enums.BookFileExtension;
import org.booklore.model.enums.BookFileType;
import org.booklore.util.FileUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A folder in BookDrop that is one audiobook of several files (hl-67n.62.2). The rule is the library scan's:
 * two or more audio files side by side that are not each a book of a series. Stricter here: nothing else that
 * could be a book anywhere below, so importing the folder as one never hides a second book.
 */
@Slf4j
public final class AudiobookFolder {

    private static final int MIN_FILES = 2;

    private AudiobookFolder() {
    }

    public static boolean is(Path dir) {
        if (dir == null || !Files.isDirectory(dir) || FileUtils.shouldIgnore(dir)) {
            return false;
        }
        List<Path> audio = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                if (FileUtils.shouldIgnore(p)) {
                    continue;
                }
                Optional<BookFileExtension> ext = BookFileExtension.fromFileName(p.toFile().getName());
                if (ext.isEmpty()) {
                    continue;
                }
                if (ext.get().getType() != BookFileType.AUDIOBOOK || !dir.equals(p.getParent())) {
                    return false;
                }
                audio.add(p);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot look into bookdrop folder {}: {}", dir, e.getMessage());
            return false;
        }
        return audio.size() >= MIN_FILES && !FileUtils.isSeriesFolder(audio);
    }

    /** The same files, with those of one audiobook replaced by their folder. The BookDrop folder itself never is one. */
    public static List<Path> collapse(List<Path> files, Path bookdrop) {
        Set<Path> out = new LinkedHashSet<>();
        Map<Path, Boolean> known = new HashMap<>();
        for (Path file : files) {
            Path dir = file.getParent();
            boolean folder = dir != null && !dir.equals(bookdrop) && known.computeIfAbsent(dir, AudiobookFolder::is);
            out.add(folder ? dir : file);
        }
        return List.copyOf(out);
    }

    /** The file to read tags and the cover from: the first of a folder, or the file itself. */
    public static File representative(File file) {
        if (!file.isDirectory()) {
            return file;
        }
        return FileUtils.getFirstAudioFileInFolder(file.toPath()).map(Path::toFile).orElse(file);
    }

    public static Optional<BookFileType> typeOf(Path file) {
        return Files.isDirectory(file)
                ? Optional.of(BookFileType.AUDIOBOOK)
                : BookFileExtension.fromFileName(file.toFile().getName()).map(BookFileExtension::getType);
    }

    public static long size(Path dir) throws IOException {
        long total = 0;
        for (Path file : contents(dir)) {
            total += Files.size(file);
        }
        return total;
    }

    /** Copies into a folder that must not exist yet, so what is there can always be removed again. */
    public static void copy(Path source, Path target) throws IOException {
        Files.createDirectory(target);
        try {
            for (Path file : contents(source)) {
                Path to = target.resolve(source.relativize(file));
                Path parent = to.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.copy(file, to);
            }
        } catch (IOException | RuntimeException e) {
            delete(target);
            throw e;
        }
    }

    /** Removes the files that count as the audiobook, then the folders left empty; anything else stays. */
    public static void delete(Path dir) throws IOException {
        for (Path file : contents(dir)) {
            Files.delete(file);
        }
        List<Path> folders;
        try (Stream<Path> walk = Files.walk(dir)) {
            folders = walk.filter(Files::isDirectory).sorted(Comparator.reverseOrder()).toList();
        }
        for (Path folder : folders) {
            try (Stream<Path> left = Files.list(folder)) {
                if (left.findAny().isPresent()) {
                    continue;
                }
            }
            Files.delete(folder);
        }
    }

    /** Audio and what came with it (cover, cue sheet, notes); not hidden or half-copied files. */
    private static List<Path> contents(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).filter(p -> !FileUtils.shouldIgnore(p)).sorted().toList();
        }
    }
}
