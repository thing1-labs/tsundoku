package org.booklore.tsundoku.bookdrop;

import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.BookLoreUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Default import destinations and the library settings behind them (hl-67n.101). */
@RestController
@RequestMapping("/api/v1/tsundoku")
public class ImportDestinationController {

    private final ImportDestinationService service;
    private final AuthenticationService authentication;

    public ImportDestinationController(ImportDestinationService service, AuthenticationService authentication) {
        this.service = service;
        this.authentication = authentication;
    }

    /** {@code mine} is the caller's own choice (null = the main library); {@code choices} the libraries they may pick. */
    public record LibrarySettings(Long main, Long mine, List<ImportDestinationService.LibraryChoice> choices) {
    }

    public record LibraryChoiceRequest(Long libraryId) {
    }

    @GetMapping("/bookdrop/destinations")
    @PreAuthorize("@securityUtil.canAccessBookdrop() or @securityUtil.isAdmin()")
    public List<ImportDestinationService.FileDestination> destinations() {
        return service.destinations();
    }

    @GetMapping("/libraries/settings")
    public LibrarySettings settings() {
        long userId = userId();
        List<ImportDestinationService.LibraryChoice> choices = service.libraries().stream()
                .filter(l -> service.canSee(userId, l.id())).toList();
        return new LibrarySettings(service.mainLibrary().orElse(null), service.requestLibrary(userId).orElse(null), choices);
    }

    @PutMapping("/libraries/main")
    @PreAuthorize("@securityUtil.isAdmin()")
    public ResponseEntity<Void> setMain(@RequestBody LibraryChoiceRequest request) {
        if (request.libraryId() == null) {
            throw ApiError.INVALID_INPUT.createException("Choose a library.");
        }
        service.setMainLibrary(request.libraryId());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/libraries/mine")
    public ResponseEntity<Void> setMine(@RequestBody LibraryChoiceRequest request) {
        service.setRequestLibrary(userId(), request.libraryId());
        return ResponseEntity.noContent().build();
    }

    private long userId() {
        BookLoreUser user = authentication.getAuthenticatedUser();
        if (user == null || user.getId() == null) {
            throw ApiError.FORBIDDEN.createException("Not signed in");
        }
        return user.getId();
    }
}
