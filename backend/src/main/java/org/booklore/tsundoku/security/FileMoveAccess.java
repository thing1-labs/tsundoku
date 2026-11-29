package org.booklore.tsundoku.security;

import lombok.RequiredArgsConstructor;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.dto.Library;
import org.booklore.model.dto.request.FileMoveRequest;
import org.booklore.repository.BookRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tsundoku (hl-67n.42): upstream's move endpoint checks only the "manage library" permission, so a
 * user with it could move the files of a book in a library they cannot see, or into one. A non-admin
 * may move a book only from and to libraries assigned to them.
 */
@Component
@RequiredArgsConstructor
public class FileMoveAccess {

    private final AuthenticationService authenticationService;
    private final BookRepository bookRepository;

    public void check(FileMoveRequest request) {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        if (user == null) {
            throw ApiError.FORBIDDEN.createException("Not signed in");
        }
        if (user.getPermissions() != null && user.getPermissions().isAdmin()) {
            return;
        }
        Set<Long> allowed = user.getAssignedLibraries() == null ? Set.of()
                : user.getAssignedLibraries().stream().map(Library::getId).collect(Collectors.toSet());
        List<FileMoveRequest.Move> moves = request == null || request.getMoves() == null ? List.of() : request.getMoves();
        for (FileMoveRequest.Move move : moves) {
            if (move.getTargetLibraryId() != null && !allowed.contains(move.getTargetLibraryId())) {
                throw ApiError.FORBIDDEN.createException("No access to the target library");
            }
            Long from = move.getBookId() == null ? null : bookRepository.findById(move.getBookId())
                    .map(b -> b.getLibrary() == null ? null : b.getLibrary().getId())
                    .orElse(null);
            // an unknown book is refused too, so the answer does not reveal which ids exist
            if (from == null || !allowed.contains(from)) {
                throw ApiError.FORBIDDEN.createException("No access to this book");
            }
        }
    }
}
