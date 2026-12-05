package org.booklore.tsundoku.integration;

import org.booklore.tsundoku.wants.WantEntity.Formats;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/** What a queued book still needs, from what its requesters asked for and what the library has. */
final class Needs {

    private Needs() {
    }

    /**
     * EBOOK and AUDIOBOOK each when someone asked for that kind and the library has none of it;
     * ANY when someone asked for either and the library has neither. ANY is dropped when a
     * specific kind is needed anyway, since getting that one satisfies "either" too. Empty means
     * the book is done.
     */
    static List<String> of(Collection<Formats> requested, Set<String> owned) {
        boolean hasEbook = owned.contains("EBOOK");
        boolean hasAudio = owned.contains("AUDIOBOOK");
        List<String> out = new ArrayList<>();
        boolean both = requested.contains(Formats.BOTH);
        if ((both || requested.contains(Formats.EBOOK)) && !hasEbook) {
            out.add("EBOOK");
        }
        if ((both || requested.contains(Formats.AUDIOBOOK)) && !hasAudio) {
            out.add("AUDIOBOOK");
        }
        if (out.isEmpty() && requested.contains(Formats.ANY) && !hasEbook && !hasAudio) {
            out.add("ANY");
        }
        return out;
    }

    /** One requester: what they asked for, and what their own libraries already have of it. */
    record Request(Formats formats, Set<String> ownedForThem) {
    }

    /**
     * What a tool should download. Only requesters still waiting count: their own libraries lack
     * what they asked for. Then only what no library has at all: a book already in a library the
     * requester cannot see is a local copy for the admin to approve (hl-67n.44, Jarod 11-30), not a
     * download.
     */
    static List<String> toDownload(Collection<Request> requests, Set<String> ownedAnywhere) {
        List<Formats> waiting = requests.stream()
                .filter(r -> !of(List.of(r.formats()), r.ownedForThem()).isEmpty())
                .map(Request::formats).toList();
        return of(waiting, ownedAnywhere);
    }
}
