package org.booklore.tsundoku.catalog;

import org.booklore.model.dto.BookLoreUser;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserLookupAllowanceTest {

    private final HardcoverRateLimitTest.FakeClock clock = new HardcoverRateLimitTest.FakeClock();
    private final UserLookupAllowance allowance = new UserLookupAllowance(3, clock);

    @AfterEach
    void clearLogin() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aUserIsStoppedAtTheLimitAndToldWhenALookupFreesUp() {
        Instant first = clock.now;
        allowance.spend(7L, false);
        clock.now = clock.now.plus(Duration.ofHours(1));
        allowance.spend(7L, false);
        allowance.spend(7L, false);

        assertThatThrownBy(() -> allowance.spend(7L, false))
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> {
                    assertThat(e.reason()).isEqualTo(Reason.USER_LIMIT);
                    assertThat(e.retryAfter()).isEqualTo(first.plus(Duration.ofHours(24)));
                });
    }

    @Test
    void lookupsOlderThanADayNoLongerCount() {
        allowance.spend(7L, false);
        allowance.spend(7L, false);
        allowance.spend(7L, false);

        clock.now = clock.now.plus(Duration.ofHours(24));

        assertThatCode(() -> allowance.spend(7L, false)).doesNotThrowAnyException();
    }

    @Test
    void oneUsersLookupsDoNotCountAgainstAnother() {
        for (int i = 0; i < 3; i++) {
            allowance.spend(7L, false);
        }

        assertThatCode(() -> allowance.spend(8L, false)).doesNotThrowAnyException();
    }

    @Test
    void adminsAreNotLimited() {
        assertThatNoException().isThrownBy(() -> {
            for (int i = 0; i < 10; i++) {
                allowance.spend(1L, true);
            }
        });
    }

    @Test
    void backgroundWorkWithNoLoginIsNotLimited() {
        assertThatNoException().isThrownBy(() -> {
            for (int i = 0; i < 10; i++) {
                allowance.spend();
            }
        });
    }

    @Test
    void theLoggedInUserIsTheOneCharged() {
        login(7L, false);
        for (int i = 0; i < 3; i++) {
            allowance.spend();
        }
        assertThatThrownBy(allowance::spend).isInstanceOf(CatalogUnavailableException.class);

        login(1L, true);
        assertThatCode(allowance::spend).doesNotThrowAnyException();
    }

    @Test
    void aLimitOfZeroSwitchesTheCapOff() {
        UserLookupAllowance off = new UserLookupAllowance(0, clock);
        assertThatNoException().isThrownBy(() -> {
            for (int i = 0; i < 10; i++) {
                off.spend(7L, false);
            }
        });
    }

    private static void login(long id, boolean admin) {
        BookLoreUser.UserPermissions permissions = new BookLoreUser.UserPermissions();
        permissions.setAdmin(admin);
        BookLoreUser user = BookLoreUser.builder().id(id).permissions(permissions).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
