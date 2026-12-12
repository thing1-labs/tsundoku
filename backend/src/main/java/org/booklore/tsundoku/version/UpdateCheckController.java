package org.booklore.tsundoku.version;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Tsundoku: update check", description = "Whether Tsundoku looks for a newer release on GitHub (admins)")
@RequestMapping("/api/v1/tsundoku/update-check")
@RestController
@RequiredArgsConstructor
@PreAuthorize("@securityUtil.isAdmin()")
public class UpdateCheckController {

    private final UpdateCheck updateCheck;

    public record Setting(boolean enabled) {
    }

    @Operation(summary = "Whether the update check is on")
    @GetMapping
    public ResponseEntity<Setting> get() {
        return ResponseEntity.ok(new Setting(updateCheck.enabled()));
    }

    @Operation(summary = "Turn the update check on or off")
    @PutMapping
    public ResponseEntity<Setting> set(@RequestBody Setting body) {
        return ResponseEntity.ok(new Setting(updateCheck.setEnabled(body.enabled())));
    }
}
