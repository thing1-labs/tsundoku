package org.booklore.tsundoku.discovery;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.dto.Library;
import org.booklore.model.entity.UserContentRestrictionEntity;
import org.booklore.model.enums.ContentRestrictionMode;
import org.booklore.model.enums.ContentRestrictionType;
import org.booklore.repository.UserContentRestrictionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The ownership index is kept a minute per library scope (hl-67n.24 item 7). */
class LocalLibraryTest {

    private final AuthenticationService auth = mock(AuthenticationService.class);
    private final UserContentRestrictionRepository restrictions = mock(UserContentRestrictionRepository.class);
    private final EntityManager em = mock(EntityManager.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final MovableClock clock = new MovableClock();

    private static final class MovableClock extends Clock {
        Instant now = Instant.parse("2026-11-19T12:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
    private LocalLibrary library;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        TypedQuery<Object[]> empty = mock(TypedQuery.class);
        when(empty.getResultList()).thenReturn(List.of());
        when(em.createQuery(anyString(), eq(Object[].class))).thenReturn(empty);
        library = new LocalLibrary(auth, restrictions, new TransactionTemplate(txManager), clock);
        ReflectionTestUtils.setField(library, "em", em);
    }

    private static BookLoreUser user(long id, boolean admin, long... libraries) {
        BookLoreUser.UserPermissions p = new BookLoreUser.UserPermissions();
        p.setAdmin(admin);
        List<Library> assigned = java.util.Arrays.stream(libraries).mapToObj(l -> Library.builder().id(l).build()).toList();
        return BookLoreUser.builder().id(id).username("u" + id).permissions(p).assignedLibraries(assigned).build();
    }

    private int builds() {
        // each build runs 3 queries
        return mockingDetails(em).getInvocations().size() / 3;
    }

    @Test
    void aSecondPageWithinAMinuteReusesTheIndex() {
        when(auth.getAuthenticatedUser()).thenReturn(user(2, false, 1));
        library.indexForCurrentUser();
        clock.now = clock.now.plus(Duration.ofSeconds(59));
        library.indexForCurrentUser();
        assertThat(builds()).isEqualTo(1);

        clock.now = clock.now.plus(Duration.ofSeconds(2));
        library.indexForCurrentUser();
        assertThat(builds()).isEqualTo(2);
    }

    @Test
    void aCacheHitOpensNoTransaction() {
        when(auth.getAuthenticatedUser()).thenReturn(user(2, false, 1));
        library.indexForCurrentUser(); // reads the restrictions and builds
        clearInvocations(txManager, restrictions);
        library.indexForCurrentUser();
        verifyNoInteractions(txManager, restrictions);
    }

    @Test
    void restrictionsAreReadOncePerMinuteAndNeverForAdmins() {
        when(auth.getAuthenticatedUser()).thenReturn(user(2, false, 1));
        library.indexForCurrentUser();
        library.indexForCurrentUser();
        verify(restrictions, times(1)).findByUserId(2L);
        clock.now = clock.now.plus(Duration.ofSeconds(61));
        library.indexForCurrentUser();
        verify(restrictions, times(2)).findByUserId(2L);

        when(auth.getAuthenticatedUser()).thenReturn(user(1, true));
        library.indexForCurrentUser();
        verify(restrictions, never()).findByUserId(1L);
    }

    @Test
    void theRestrictionKeySeparatesDifferentRestrictionsAndIgnoresOrderAndCase() {
        UserContentRestrictionEntity horror = restriction(ContentRestrictionType.CATEGORY, "Horror");
        UserContentRestrictionEntity adult = restriction(ContentRestrictionType.CONTENT_RATING, "adult");
        assertThat(LocalLibrary.restrictionKey(List.of())).isEmpty();
        assertThat(LocalLibrary.restrictionKey(List.of(horror, adult)))
                .isEqualTo(LocalLibrary.restrictionKey(List.of(adult, restriction(ContentRestrictionType.CATEGORY, "horror"))));
        assertThat(LocalLibrary.restrictionKey(List.of(horror))).isNotEqualTo(LocalLibrary.restrictionKey(List.of(adult)));
    }

    private static UserContentRestrictionEntity restriction(ContentRestrictionType type, String value) {
        return UserContentRestrictionEntity.builder().restrictionType(type).mode(ContentRestrictionMode.EXCLUDE).value(value).build();
    }

    @Test
    void usersWithTheSameLibrariesShareAnIndexAndOthersDoNot() {
        when(auth.getAuthenticatedUser()).thenReturn(user(2, false, 1, 3));
        library.indexForCurrentUser();
        when(auth.getAuthenticatedUser()).thenReturn(user(3, false, 3, 1));
        library.indexForCurrentUser();
        assertThat(builds()).isEqualTo(1);

        when(auth.getAuthenticatedUser()).thenReturn(user(4, false, 1));
        library.indexForCurrentUser();
        when(auth.getAuthenticatedUser()).thenReturn(user(1, true));
        library.indexForCurrentUser();
        assertThat(builds()).isEqualTo(3);
    }

    @Test
    void gainingALibraryTakesEffectAtOnce() {
        when(auth.getAuthenticatedUser()).thenReturn(user(2, false, 1));
        library.indexForCurrentUser();
        when(auth.getAuthenticatedUser()).thenReturn(user(2, false, 1, 2));
        library.indexForCurrentUser();
        assertThat(builds()).isEqualTo(2);
    }

    @Test
    void invalidateOutsideATransactionClearsNow() {
        when(auth.getAuthenticatedUser()).thenReturn(user(1, true));
        library.indexForCurrentUser();
        library.invalidate();
        library.indexForCurrentUser();
        assertThat(builds()).isEqualTo(2);
    }

    @Test
    void invalidateInsideATransactionWaitsForTheCommit() {
        when(auth.getAuthenticatedUser()).thenReturn(user(1, true));
        library.indexForCurrentUser();
        TransactionSynchronizationManager.initSynchronization();
        try {
            library.invalidate();
            library.indexForCurrentUser(); // before commit: still the old index
            assertThat(builds()).isEqualTo(1);
            TransactionSynchronizationUtils.invokeAfterCommit(TransactionSynchronizationManager.getSynchronizations());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        library.indexForCurrentUser();
        assertThat(builds()).isEqualTo(2);
    }

    @Test
    void theScopeKeyIgnoresOrder() {
        assertThat(LocalLibrary.scopeKey(Optional.of(Set.of(3L, 1L)))).isEqualTo(LocalLibrary.scopeKey(Optional.of(Set.of(1L, 3L))));
        assertThat(LocalLibrary.scopeKey(Optional.empty())).isEqualTo("all");
    }
}
