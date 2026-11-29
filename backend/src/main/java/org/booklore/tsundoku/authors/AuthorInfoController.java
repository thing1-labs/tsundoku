package org.booklore.tsundoku.authors;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Bulk author bio/photo fetch for the authors page ("Fetch missing info"). */
@RestController
@RequestMapping("/api/v1/tsundoku/authors")
public class AuthorInfoController {

    private final AuthorInfoFetcher fetcher;

    public AuthorInfoController(AuthorInfoFetcher fetcher) {
        this.fetcher = fetcher;
    }

    @GetMapping("/fetch-missing")
    @PreAuthorize("@securityUtil.canEditMetadata() or @securityUtil.isAdmin()")
    public ResponseEntity<AuthorInfoFetcher.Status> status() {
        return ResponseEntity.ok(fetcher.status());
    }

    @PostMapping("/fetch-missing")
    @PreAuthorize("@securityUtil.canEditMetadata() or @securityUtil.isAdmin()")
    public ResponseEntity<AuthorInfoFetcher.Status> start() {
        return ResponseEntity.ok(fetcher.startManual());
    }
}
