package org.booklore.tsundoku.catalog;

import org.booklore.model.dto.BookLoreUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stops one user from spending the whole shared Hardcover quota. Counts the provider requests a
 * non-admin user causes with the app's key over the last 24 hours; pages served from the cache cost
 * nothing. Admins and background jobs are not limited. Counts are kept in memory, so a restart clears them.
 */
@Component
public class UserLookupAllowance {

    private static final Duration WINDOW = Duration.ofHours(24);

    private final int perUserPerDay;
    private final Clock clock;
    private final Map<Long, Deque<Instant>> spent = new ConcurrentHashMap<>();

    @Autowired
    public UserLookupAllowance(@Value("${tsundoku.catalog.user-daily-lookups:500}") int perUserPerDay) {
        this(perUserPerDay, Clock.systemUTC());
    }

    UserLookupAllowance(int perUserPerDay, Clock clock) {
        this.perUserPerDay = perUserPerDay;
        this.clock = clock;
    }

    /** No limit for anyone; for tests and tools that build the client by hand. */
    public static UserLookupAllowance unlimited() {
        return new UserLookupAllowance(0, Clock.systemUTC());
    }

    /** Counts one provider request against the current user, or throws when they are over the limit. */
    public void spend() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof BookLoreUser user)) {
            return; // background work
        }
        spend(user.getId(), user.getPermissions() != null && user.getPermissions().isAdmin());
    }

    void spend(Long userId, boolean admin) {
        if (perUserPerDay <= 0 || admin || userId == null) {
            return;
        }
        Instant now = clock.instant();
        Deque<Instant> times = spent.computeIfAbsent(userId, id -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && !times.peekFirst().isAfter(now.minus(WINDOW))) {
                times.pollFirst();
            }
            if (times.size() >= perUserPerDay) {
                throw new CatalogUnavailableException(CatalogUnavailableException.Reason.USER_LIMIT,
                        "You have reached today's limit for new catalogue lookups", times.peekFirst().plus(WINDOW));
            }
            times.addLast(now);
        }
    }
}
