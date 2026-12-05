package org.booklore.tsundoku.matching;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tsundoku (hl-67n.22): the Review Matches page. Admins only: it lists books from every library. */
@Tag(name = "Tsundoku: matching", description = "Fix which catalogue book a library book is")
@RequestMapping("/api/v1/tsundoku/match-review")
@RestController
@RequiredArgsConstructor
public class MatchReviewController {

    private final MatchReviewService review;

    @Operation(summary = "Books to review: suspect, unmatched and rejected matches")
    @GetMapping
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<MatchReviewService.Review> review() {
        return ResponseEntity.ok(review.review());
    }

    @Operation(summary = "Ask Hardcover about every stored, unlocked Hardcover id and list the ones naming another book")
    @PostMapping("/check-suspects")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<MatchReviewService.CheckResult> checkSuspects() {
        return ResponseEntity.ok(review.checkSuspects());
    }
}
