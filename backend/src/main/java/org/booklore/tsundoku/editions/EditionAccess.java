package org.booklore.tsundoku.editions;

import lombok.RequiredArgsConstructor;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.dto.Library;
import org.booklore.model.entity.BookEntity;
import org.booklore.repository.BookRepository;
import org.booklore.service.restriction.ContentRestrictionService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The caller must be allowed to see every book a request names. Same rule as upstream's
 * {@code @CheckBookAccess}, which can only check one book per request: an admin sees everything, anyone
 * else needs the book's library assigned and no content restriction hiding the book.
 */
@Component
@RequiredArgsConstructor
class EditionAccess {

    private final AuthenticationService authenticationService;
    private final BookRepository bookRepository;
    private final ContentRestrictionService contentRestrictionService;

    void requireBooks(Long... bookIds) {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        if (user == null) {
            throw ApiError.FORBIDDEN.createException("Authentication required.");
        }
        if (user.getPermissions().isAdmin()) {
            return;
        }
        Set<Long> libraries = user.getAssignedLibraries() == null ? Set.of()
                : user.getAssignedLibraries().stream().map(Library::getId).collect(Collectors.toSet());
        for (Long bookId : bookIds) {
            BookEntity book = bookRepository.findByIdWithMetadata(bookId)
                    .orElseThrow(() -> ApiError.BOOK_NOT_FOUND.createException(bookId));
            boolean visible = libraries.contains(book.getLibrary().getId())
                    && !contentRestrictionService.applyRestrictions(List.of(book), user.getId()).isEmpty();
            if (!visible) {
                throw ApiError.FORBIDDEN.createException("You are not authorized to access this book.");
            }
        }
    }
}
