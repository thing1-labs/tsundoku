package org.booklore.tsundoku.security;

import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.APIException;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.dto.Library;
import org.booklore.model.dto.request.FileMoveRequest;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.LibraryEntity;
import org.booklore.repository.BookRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** hl-67n.42: the move endpoint's "manage library" permission is not access to every library. */
class FileMoveAccessTest {

    private final AuthenticationService auth = mock(AuthenticationService.class);
    private final BookRepository books = mock(BookRepository.class);
    private final FileMoveAccess access = new FileMoveAccess(auth, books);

    @BeforeEach
    void bookTenIsInLibraryOneAndBookTwentyInLibraryTwo() {
        when(books.findById(anyLong())).thenReturn(Optional.empty());
        when(books.findById(10L)).thenReturn(Optional.of(book(1L)));
        when(books.findById(20L)).thenReturn(Optional.of(book(2L)));
    }

    @Test
    void aUserMayMoveWithinTheirOwnLibraries() {
        signedIn(false, 1L, 3L);

        assertThatCode(() -> access.check(request(10L, 3L))).doesNotThrowAnyException();
        assertThatCode(() -> access.check(request(10L, null))).doesNotThrowAnyException();
    }

    @Test
    void notABookFromALibraryTheyCannotSee() {
        signedIn(false, 1L);

        assertForbidden(request(20L, 1L));
    }

    @Test
    void notIntoALibraryTheyCannotSee() {
        signedIn(false, 1L);

        assertForbidden(request(10L, 2L));
    }

    @Test
    void anUnknownBookIsRefusedLikeAnInvisibleOne() {
        signedIn(false, 1L);

        assertForbidden(request(99L, 1L));
    }

    @Test
    void oneBadMoveRefusesTheWholeRequest() {
        signedIn(false, 1L);
        FileMoveRequest r = request(10L, 1L);
        r.getMoves().add(move(20L, 1L));

        assertForbidden(r);
    }

    @Test
    void anAdminMayMoveAnything() {
        signedIn(true);

        assertThatCode(() -> access.check(request(20L, 2L))).doesNotThrowAnyException();
    }

    private void assertForbidden(FileMoveRequest r) {
        assertThatThrownBy(() -> access.check(r)).isInstanceOf(APIException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((APIException) e).getStatus().value()).isEqualTo(403));
    }

    private void signedIn(boolean admin, Long... libraryIds) {
        BookLoreUser.UserPermissions p = new BookLoreUser.UserPermissions();
        p.setAdmin(admin);
        p.setCanManageLibrary(true);
        when(auth.getAuthenticatedUser()).thenReturn(BookLoreUser.builder().permissions(p)
                .assignedLibraries(java.util.Arrays.stream(libraryIds).map(id -> Library.builder().id(id).build()).toList()).build());
    }

    private static BookEntity book(long libraryId) {
        return BookEntity.builder().library(LibraryEntity.builder().id(libraryId).build()).build();
    }

    private static FileMoveRequest request(Long bookId, Long targetLibraryId) {
        FileMoveRequest r = new FileMoveRequest();
        r.setMoves(new java.util.ArrayList<>(List.of(move(bookId, targetLibraryId))));
        return r;
    }

    private static FileMoveRequest.Move move(Long bookId, Long targetLibraryId) {
        FileMoveRequest.Move m = new FileMoveRequest.Move();
        m.setBookId(bookId);
        m.setTargetLibraryId(targetLibraryId);
        return m;
    }
}
