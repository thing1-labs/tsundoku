package org.booklore.tsundoku.integration;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.integration.IntegrationDtos.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The integration API for acquisition tools (hl-67n.44): read the queue, report progress.
 * Integration token only (IntegrationAuthFilter); see docs/integration-api.md.
 */
@Tag(name = "Tsundoku: integration API", description = "For acquisition tools, with an integration token: the queue and status reports")
@RequestMapping(IntegrationApiController.BASE)
@Validated
@RestController
@RequiredArgsConstructor
public class IntegrationApiController {

    public static final String BASE = "/api/v1/tsundoku/integration";

    private final AcquisitionService acquisition;
    private final org.booklore.tsundoku.gallery.GalleryService gallery;

    @Operation(summary = "Check the token: returns the integration's name and the API version")
    @GetMapping("/ping")
    public ResponseEntity<Ping> ping(@AuthenticationPrincipal IntegrationPrincipal caller) {
        return ResponseEntity.ok(acquisition.ping(caller));
    }

    @Operation(summary = "The queue: books an admin approved that the library does not have yet, oldest first")
    @GetMapping("/queue")
    public ResponseEntity<Feed> queue() {
        return ResponseEntity.ok(acquisition.feed());
    }

    @Operation(summary = "One queued book")
    @GetMapping("/queue/{id}")
    public ResponseEntity<QueuedBook> book(@PathVariable String id) {
        return ResponseEntity.ok(acquisition.book(id));
    }

    @Operation(summary = "Report on a queued book: searching, downloading (with progress), imported, or failed (with a reason)")
    @PostMapping("/queue/{id}/status")
    public ResponseEntity<BookStatus> report(@AuthenticationPrincipal IntegrationPrincipal caller, @PathVariable String id,
                                         @RequestBody @Valid Report report) {
        return ResponseEntity.ok(acquisition.report(caller, id, report));
    }

    @Operation(summary = "This service's settings, as set on Settings -> Integrations (hl-67n.105); secrets included, for this token only")
    @GetMapping("/settings")
    public ResponseEntity<org.booklore.tsundoku.gallery.GalleryDtos.ServiceSettings> settings(@AuthenticationPrincipal IntegrationPrincipal caller) {
        return ResponseEntity.ok(gallery.serviceSettings(caller.id()));
    }

    @Operation(summary = "Everything reported on a book so far, oldest first")
    @GetMapping("/queue/{id}/history")
    public ResponseEntity<List<Event>> history(@PathVariable String id) {
        return ResponseEntity.ok(acquisition.history(id));
    }
}
