package org.booklore.tsundoku.matching;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.booklore.config.security.annotation.CheckBookAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tsundoku: Fix Match, pointing a library book at the right catalogue book. */
@Tag(name = "Tsundoku: matching", description = "Fix which catalogue book a library book is")
@RequestMapping("/api/v1/tsundoku/books")
@Validated
@RestController
@RequiredArgsConstructor
public class BookMatchController {

    private final BookMatchService matches;

    public record MatchRequest(@NotBlank String catalogId) {
    }

    @Operation(summary = "Match a library book to a catalogue book; locks the Hardcover ids and clears ids from another book")
    @PutMapping("/{bookId}/match")
    @PreAuthorize("@securityUtil.canEditMetadata() or @securityUtil.isAdmin()")
    @CheckBookAccess(bookIdParam = "bookId")
    public ResponseEntity<BookMatchService.MatchResult> match(@PathVariable Long bookId, @RequestBody @Validated MatchRequest request) {
        return ResponseEntity.ok(matches.match(bookId, request.catalogId()));
    }
}
