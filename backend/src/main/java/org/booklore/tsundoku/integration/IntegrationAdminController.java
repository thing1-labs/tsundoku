package org.booklore.tsundoku.integration;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.integration.IntegrationDtos.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Integration tokens, for admins (hl-67n.44). The tools themselves use IntegrationApiController. */
@Tag(name = "Tsundoku: integrations", description = "Make and revoke integration tokens (admins)")
@RequestMapping("/api/v1/tsundoku/integrations")
@Validated
@RestController
@RequiredArgsConstructor
public class IntegrationAdminController {

    private final IntegrationService integrations;
    private final AcquisitionService acquisition;
    private final DeliveryService deliveries;

    @Operation(summary = "Every integration, revoked ones included (admins)")
    @GetMapping
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<List<IntegrationView>> list() {
        return ResponseEntity.ok(integrations.list());
    }

    @Operation(summary = "Make an integration; the response holds its token, which is not shown again (admins)")
    @PostMapping
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<CreatedIntegration> create(@RequestBody @Valid CreateIntegration request) {
        return ResponseEntity.ok(integrations.create(request.name()));
    }

    @Operation(summary = "The latest download report per format of each book, keyed by catalogue id (admins)")
    @GetMapping("/acquisitions")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Map<String, List<BookStatus>>> acquisitions() {
        return ResponseEntity.ok(acquisition.allStatuses());
    }

    @Operation(summary = "Everything the tools reported on one book, oldest first (admins)")
    @GetMapping("/acquisitions/{catalogId}/history")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<List<Event>> history(@PathVariable String catalogId) {
        return ResponseEntity.ok(acquisition.history(catalogId));
    }

    @Operation(summary = "Which tool put a file into BookDrop, by file name (admins)")
    @GetMapping("/deliveries")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Map<String, String>> deliveries() {
        return ResponseEntity.ok(deliveries.deliveredBy());
    }

    @Operation(summary = "Try a failed download again: clears its failed status (admins)")
    @PostMapping("/acquisitions/{catalogId}/retry")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Void> retry(@PathVariable String catalogId) {
        acquisition.retry(catalogId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Revoke an integration's token; the tool is refused from then on (admins)")
    @DeleteMapping("/{id}")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Void> revoke(@PathVariable long id) {
        integrations.revokeManual(id);
        return ResponseEntity.noContent().build();
    }
}
