package org.booklore.tsundoku.matching;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.booklore.config.security.annotation.CheckLibraryAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Tsundoku: give existing books the ISBN their own pages print, previewed first (hl-67n.34). */
@Tag(name = "Tsundoku: matching", description = "Fix which catalogue book a library book is")
@RequestMapping("/api/v1/tsundoku/own-isbns")
@RestController
@RequiredArgsConstructor
public class OwnIsbnController {

    private final OwnIsbnService service;

    @Operation(summary = "List the books whose own pages print another ISBN than the one on record, and what would change")
    @GetMapping
    @PreAuthorize("@securityUtil.canManageLibrary() or @securityUtil.isAdmin()")
    @CheckLibraryAccess(libraryIdParam = "libraryId")
    public ResponseEntity<List<OwnIsbnService.Change>> preview(@RequestParam Long libraryId) {
        return ResponseEntity.ok(service.preview(libraryId));
    }

    @Operation(summary = "Set those ISBNs; locked ISBNs are left alone")
    @PostMapping
    @PreAuthorize("@securityUtil.canManageLibrary() or @securityUtil.isAdmin()")
    @CheckLibraryAccess(libraryIdParam = "libraryId")
    public ResponseEntity<List<OwnIsbnService.Change>> apply(@RequestParam Long libraryId) {
        return ResponseEntity.ok(service.apply(libraryId));
    }
}
