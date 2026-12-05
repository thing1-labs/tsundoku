package org.booklore.tsundoku.wants;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.wants.WantDtos.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Tsundoku F3: the wishlist. Everyone can Want; only admins can Get or decline. */
@Tag(name = "Tsundoku: wishlist", description = "Want (everyone), Get and decline (admins), Hardcover Want to Read import")
@RequestMapping("/api/v1/tsundoku/wants")
@Validated
@RestController
@RequiredArgsConstructor
public class WantController {

    private final WantService wants;
    private final RequestSettings settings;

    @Operation(summary = "Your wishlist, each entry marked when it's already in the library")
    @GetMapping
    public ResponseEntity<List<WantView>> mine() {
        return ResponseEntity.ok(wants.mine());
    }

    @Operation(summary = "Want a book (for non-admins this is also a request to the admins)")
    @PostMapping
    public ResponseEntity<WantView> want(@RequestBody @Valid WantRequest request) {
        return ResponseEntity.ok(wants.want(request.catalogId(), request.formats()));
    }

    @Operation(summary = "Want several books of a series at once; ones already wanted, answered or owned are left alone")
    @PostMapping("/series")
    public ResponseEntity<List<WantView>> wantSeries(@RequestBody @Valid SeriesWantRequest request) {
        return ResponseEntity.ok(wants.wantSeries(request.seriesId(), request.catalogIds(), request.formats()));
    }

    @Operation(summary = "Remove a wishlist entry (your own; admins any)")
    @DeleteMapping("/{wantId}")
    public ResponseEntity<Void> remove(@PathVariable long wantId) {
        wants.remove(wantId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Import your Hardcover Want to Read shelf (uses the key in your Hardcover sync settings)")
    @PostMapping("/import/hardcover")
    public ResponseEntity<ImportResult> importHardcover() {
        return ResponseEntity.ok(wants.importHardcover());
    }

    @Operation(summary = "Everyone's wants, one row per book, open requests first (admins)")
    @GetMapping("/requests")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<List<RequestView>> requests() {
        return ResponseEntity.ok(wants.requests());
    }

    @Operation(summary = "Get a book: queue it for download and mark everyone's request queued (admins)")
    @PostMapping("/get")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<WantView> get(@RequestBody @Valid WantRequest request) {
        return ResponseEntity.ok(wants.get(request.catalogId(), request.formats()));
    }

    @Operation(summary = "Approve the open requests for several books, each in the format asked for (admins)")
    @PostMapping("/approve")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Map<String, Integer>> approve(@RequestBody @Valid ApproveRequest request) {
        return ResponseEntity.ok(Map.of("approved", wants.approve(request.catalogIds())));
    }

    @Operation(summary = "Request settings: late joiners, and copy or hardlink per format (admins)")
    @GetMapping("/settings")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<RequestSettings.Values> getSettings() {
        return ResponseEntity.ok(settings.get());
    }

    @Operation(summary = "Change the request settings (admins)")
    @PutMapping("/settings")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<RequestSettings.Values> putSettings(@RequestBody @Valid RequestSettings.Values values) {
        return ResponseEntity.ok(settings.set(values));
    }

    @Operation(summary = "Decline the open requests for a book, with an optional note (admins)")
    @PostMapping("/decline")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Map<String, Integer>> decline(@RequestBody @Valid DeclineRequest request) {
        return ResponseEntity.ok(Map.of("declined", wants.decline(request.catalogId(), request.note())));
    }
}
