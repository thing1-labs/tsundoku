package org.booklore.tsundoku.authors;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * "Combine duplicate authors" on the authors page (hl-67n.104). Admins only: the list names
 * authors from every library, whatever libraries the caller may see.
 */
@RestController
@RequestMapping("/api/v1/tsundoku/authors/duplicates")
public class AuthorDuplicateController {

    private final AuthorDuplicateService service;

    public AuthorDuplicateController(AuthorDuplicateService service) {
        this.service = service;
    }

    public record MergeRequest(@NotNull Long keepId, @NotEmpty List<Long> mergeIds) {
    }

    public record DismissRequest(@NotEmpty List<Long> authorIds) {
    }

    @GetMapping
    @PreAuthorize("@securityUtil.isAdmin()")
    public List<AuthorDuplicateFinder.Group> suggestions() {
        return service.suggestions();
    }

    @PostMapping("/merge")
    @PreAuthorize("@securityUtil.isAdmin()")
    public AuthorDuplicateService.MergeResult merge(@RequestBody @Valid MergeRequest request) {
        return service.merge(request.keepId(), request.mergeIds());
    }

    @PostMapping("/dismiss")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Void> dismiss(@RequestBody @Valid DismissRequest request) {
        service.dismiss(request.authorIds());
        return ResponseEntity.noContent().build();
    }
}
