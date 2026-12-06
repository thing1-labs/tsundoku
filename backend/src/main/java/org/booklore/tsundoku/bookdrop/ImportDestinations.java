package org.booklore.tsundoku.bookdrop;

import java.util.*;

/**
 * Where a BookDrop file goes by default (hl-67n.101): which library, and which of its folders.
 * Pure rules; {@link ImportDestinationService} supplies the facts.
 */
public final class ImportDestinations {

    /** A library folder and how many ebooks and audiobooks are already in it. */
    public record Folder(long libraryId, long pathId, long ebooks, long audiobooks) {
        long of(boolean audiobook) {
            return audiobook ? audiobooks : ebooks;
        }
    }

    public enum Why {
        /** Everyone who requested the book chose this library for their requests. */
        REQUESTED,
        /** The main library: nobody requested it, the requesters chose nothing, or they chose different libraries. */
        MAIN
    }

    public record Destination(long libraryId, Long pathId, Why why) {
    }

    private ImportDestinations() {
    }

    /**
     * @param requesterLibraries each requester's chosen library, empty when they chose none
     * @param main               the main library
     */
    public static Destination choose(List<Optional<Long>> requesterLibraries, long main, boolean audiobook, List<Folder> folders) {
        Set<Long> chosen = new HashSet<>();
        for (Optional<Long> l : requesterLibraries) {
            chosen.add(l.orElse(main));
        }
        boolean requested = chosen.size() == 1 && !chosen.contains(main);
        long library = requested ? chosen.iterator().next() : main;
        return new Destination(library, folder(library, audiobook, folders), requested ? Why.REQUESTED : Why.MAIN);
    }

    /**
     * The folder of this library already holding the most books of this format; a library with one
     * folder takes it. Null when that is not known (several folders, none holding this format yet):
     * then a person picks.
     */
    static Long folder(long libraryId, boolean audiobook, List<Folder> folders) {
        List<Folder> mine = folders.stream().filter(f -> f.libraryId() == libraryId).toList();
        if (mine.size() == 1) {
            return mine.getFirst().pathId();
        }
        return mine.stream().filter(f -> f.of(audiobook) > 0)
                .max(Comparator.comparingLong((Folder f) -> f.of(audiobook))
                        // On a tie, the folder holding fewer books of the other format.
                        .thenComparing(Comparator.comparingLong((Folder f) -> f.of(!audiobook)).reversed()))
                .map(Folder::pathId)
                .orElse(null);
    }
}
