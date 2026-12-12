package org.booklore.tsundoku.wants;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public final class WantDtos {

    private WantDtos() {
    }

    /** Library books that are this book, and which formats we have. */
    public record OwnedView(List<Long> bookIds, Set<String> formats) {
    }

    public record WantView(
            long id,
            String catalogId,
            String title,
            List<String> authors,
            String seriesName,
            Float seriesPosition,
            String imageUrl,
            Integer releaseYear,
            String formats,
            String status,
            String origin,
            String note,
            Instant createdAt,
            Instant decidedAt,
            Instant arrivedAt,
            OwnedView owned) {
    }

    public record Requester(long wantId, long userId, String name, String formats, String status, String note, Instant createdAt) {
    }

    public record RequestView(
            String catalogId,
            String title,
            List<String> authors,
            String seriesName,
            Float seriesPosition,
            String imageUrl,
            Integer releaseYear,
            String status,
            List<Requester> requesters,
            OwnedView owned) {
    }

    public record ImportResult(int onShelf, int added, int alreadyInLibrary, int alreadyListed) {
    }

    public record WantRequest(@NotBlank @Size(max = 64) String catalogId, WantEntity.Formats formats) {
    }

    /** The books of a series to want: the ones the reader saw as missing, so hidden duplicates are not asked for. */
    public record SeriesWantRequest(@NotBlank @Size(max = 64) String seriesId,
                                    @NotEmpty @Size(max = 300) Set<@NotBlank @Size(max = 64) String> catalogIds,
                                    WantEntity.Formats formats) {
    }

    public record ApproveRequest(@NotEmpty @Size(max = 300) Set<@NotBlank @Size(max = 64) String> catalogIds) {
    }

    public record DeclineRequest(@NotBlank @Size(max = 64) String catalogId, @Size(max = 500) String note) {
    }
}
