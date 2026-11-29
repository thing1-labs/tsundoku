package org.booklore.tsundoku.matching;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.booklore.config.security.annotation.CheckLibraryAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Tsundoku: take the series out of existing titles, previewed first (hl-67n.33). */
@Tag(name = "Tsundoku: matching", description = "Fix which catalogue book a library book is")
@RequestMapping("/api/v1/tsundoku/series-in-titles")
@RestController
@RequiredArgsConstructor
public class SeriesInTitleController {

    private final SeriesInTitleService service;

    @Operation(summary = "List the books whose title carries their series, and what would change")
    @GetMapping
    @PreAuthorize("@securityUtil.canManageLibrary() or @securityUtil.isAdmin()")
    @CheckLibraryAccess(libraryIdParam = "libraryId")
    public ResponseEntity<List<SeriesInTitleService.Change>> preview(@RequestParam Long libraryId) {
        return ResponseEntity.ok(service.preview(libraryId));
    }

    @Operation(summary = "Take the series out of those titles and into the series fields; locked fields are left alone")
    @PostMapping
    @PreAuthorize("@securityUtil.canManageLibrary() or @securityUtil.isAdmin()")
    @CheckLibraryAccess(libraryIdParam = "libraryId")
    public ResponseEntity<List<SeriesInTitleService.Change>> apply(@RequestParam Long libraryId) {
        return ResponseEntity.ok(service.apply(libraryId));
    }
}
