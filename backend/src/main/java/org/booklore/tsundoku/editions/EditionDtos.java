package org.booklore.tsundoku.editions;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;

/** Request and response shapes for the "Combine editions" API. */
public final class EditionDtos {

    private EditionDtos() {
    }

    public record EditionBook(
            Long id,
            String title,
            String subtitle,
            List<String> authors,
            String seriesName,
            Float seriesNumber,
            List<String> formats,
            String narrator,
            Instant coverUpdatedOn) {
    }

    public record EditionSuggestion(
            EditionMatch.Confidence confidence,
            List<String> reasons,
            boolean ambiguous,
            EditionBook audiobook,
            EditionBook ebook) {
    }

    /** Combine the audiobook book into the ebook book. */
    public record CombineRequest(@NotNull Long ebookBookId, @NotNull Long audiobookBookId) {
    }

    public record DismissRequest(@NotNull Long ebookBookId, @NotNull Long audiobookBookId) {
    }
}
