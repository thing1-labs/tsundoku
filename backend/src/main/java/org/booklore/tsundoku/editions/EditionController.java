package org.booklore.tsundoku.editions;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.booklore.config.security.annotation.CheckLibraryAccess;
import org.booklore.model.dto.response.AttachBookFileResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Tsundoku F5: find and combine ebook and audiobook editions of the same work. */
@Tag(name = "Tsundoku: editions", description = "Find and combine ebook and audiobook editions of the same work")
@RequestMapping("/api/v1/tsundoku/editions")
@Validated
@RestController
@RequiredArgsConstructor
public class EditionController {

    private final EditionSuggestionService suggestionService;
    private final EditionMergeService mergeService;
    private final EditionAccess access;

    @Operation(summary = "Suggest audiobooks and ebooks in a library that look like the same work")
    @GetMapping("/suggestions")
    @PreAuthorize("@securityUtil.canManageLibrary() or @securityUtil.isAdmin()")
    @CheckLibraryAccess(libraryIdParam = "libraryId")
    public ResponseEntity<List<EditionDtos.EditionSuggestion>> suggestions(@RequestParam Long libraryId) {
        return ResponseEntity.ok(suggestionService.suggestions(libraryId));
    }

    @Operation(summary = "Combine an audiobook book into an ebook book. Nothing moves on disk.",
            description = "Same response as attach-file: the updated book and the id of the removed audiobook book.")
    @PostMapping("/combine")
    @PreAuthorize("@securityUtil.canManageLibrary() or @securityUtil.isAdmin()")
    public ResponseEntity<AttachBookFileResponse> combine(@RequestBody @Valid EditionDtos.CombineRequest request) {
        access.requireBooks(request.ebookBookId(), request.audiobookBookId());
        return ResponseEntity.ok(mergeService.combine(request.ebookBookId(), request.audiobookBookId()));
    }

    @Operation(summary = "Mark two books as not the same work, so they stop being suggested")
    @PostMapping("/dismiss")
    @PreAuthorize("@securityUtil.canManageLibrary() or @securityUtil.isAdmin()")
    public ResponseEntity<Void> dismiss(@RequestBody @Valid EditionDtos.DismissRequest request) {
        access.requireBooks(request.ebookBookId(), request.audiobookBookId());
        suggestionService.dismiss(request.ebookBookId(), request.audiobookBookId());
        return ResponseEntity.noContent().build();
    }
}
