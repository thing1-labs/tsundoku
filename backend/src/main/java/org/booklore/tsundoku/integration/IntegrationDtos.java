package org.booklore.tsundoku.integration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** What the integration API sends and accepts (hl-67n.44). Documented in docs/integration-api.md. */
public final class IntegrationDtos {

    private IntegrationDtos() {
    }

    // ---- for tools -------------------------------------------------------------------------------

    public record Ping(String integration, String api) {
    }

    public record Series(String name, Float position) {
    }

    public record Requester(String name, String formats, Instant requestedAt) {
    }

    /** A report. The format is null when the tool named none. */
    public record BookStatus(String format, String state, Integer progress, String message, String release, String integration, Instant updatedAt) {
    }

    /**
     * A queued book. {@code needs} is what the library still lacks: EBOOK, AUDIOBOOK, both, or ANY
     * (either one will do). {@code inLibrary} is what it already has. {@code statuses} is the latest
     * report per format, {@code status} the newest of them (null before the first). {@code language} is the
     * language to fetch it in (hl-67n.107): the first requester's choice on the discovery pages, else English.
     */
    public record QueuedBook(
            String id,
            String catalog,
            String catalogBookId,
            String title,
            List<String> authors,
            Series series,
            Integer releaseYear,
            String language,
            List<String> needs,
            List<String> inLibrary,
            List<Requester> requestedBy,
            Instant queuedAt,
            BookStatus status,
            List<BookStatus> statuses) {
    }

    public record Feed(List<QueuedBook> books) {
    }

    public record Report(
            @NotNull AcquisitionState state,
            @Min(0) @Max(100) Integer progress,
            @Size(max = 500) String message,
            @Size(max = 500) String release,
            @Size(max = 512) @Pattern(regexp = "[^/\\\\]+") String file,
            AcquisitionFormat format) {
    }

    public record Event(String format, String state, Integer progress, String message, String release, String integration, Instant at) {
    }

    // ---- for admins ------------------------------------------------------------------------------

    public record IntegrationView(long id, String name, String tokenHint, Instant createdAt, Instant lastUsedAt, Instant revokedAt) {
    }

    /** The only time the token is shown. */
    public record CreatedIntegration(IntegrationView integration, String token) {
    }

    public record CreateIntegration(@NotBlank @Size(max = 100) String name) {
    }
}
