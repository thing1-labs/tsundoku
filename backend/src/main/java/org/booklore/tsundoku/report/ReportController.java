package org.booklore.tsundoku.report;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.BookLoreUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * The server's part of a problem report (hl-67n.41): the caller's own recent requests and the
 * warnings and errors they caused, already redacted. Nothing about other users.
 */
@Tag(name = "Tsundoku: problem reports")
@RestController
@RequestMapping(RequestRecorder.REPORT_PATH)
@RequiredArgsConstructor
public class ReportController {

    private final AuthenticationService authenticationService;
    private final RecentRequests recent;

    public record ReportContext(String version, Instant serverTime, List<RecentRequests.Entry> requests) {
    }

    @Operation(summary = "Recent requests and server warnings for the caller's problem report")
    @GetMapping("/context")
    public ReportContext context() {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        if (user == null || user.getId() == null) {
            throw ApiError.FORBIDDEN.createException("Not signed in");
        }
        String version = System.getenv("APP_VERSION");
        return new ReportContext(version == null || version.isBlank() ? "dev" : version, Instant.now(), recent.forUser(user.getId()));
    }
}
