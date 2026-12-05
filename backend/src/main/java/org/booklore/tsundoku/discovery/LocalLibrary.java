package org.booklore.tsundoku.discovery;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.dto.Library;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.UserContentRestrictionEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.repository.UserContentRestrictionRepository;
import org.booklore.security.policy.ContentRestrictionSpecification;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The books the current user can see, in the light form ownership matching needs.
 * Admins see every library; other users only their assigned ones, minus the books their content
 * restrictions hide (same rules as upstream's browsing, so a "you own this" marker never reveals a
 * hidden book; hl-67n.24).
 *
 * <p>The ownership index is kept for a minute (hl-67n.24): every discovery page needs it, and
 * building it reads the whole library in 3 queries. It is keyed by the set of libraries the
 * caller can see, not by user, so a change to someone's library access takes effect at once and
 * users with the same access share one copy. Upstream publishes no "book changed" event, so a
 * scan's new books show as owned within a minute; the fork's own writers (Fix Match, Combine)
 * call {@link #invalidate()} so their effect shows at once. A user's content restrictions are
 * kept for the same minute, so a cache hit still needs no database; a change to them shows within
 * a minute.
 */
@Component
public class LocalLibrary {

    @PersistenceContext
    private EntityManager em;

    static final Duration INDEX_TTL = Duration.ofMinutes(1);

    private record Built(OwnershipIndex index, Instant at) {
    }

    private record Restrictions(List<UserContentRestrictionEntity> list, String key, Instant at) {
    }

    private final AuthenticationService authenticationService;
    private final UserContentRestrictionRepository restrictionRepository;
    private final TransactionTemplate readOnlyTx;
    private final Clock clock;
    /**
     * Key: sorted visible library ids, or "all" for admins, plus the restrictions if any. A handful
     * of entries at most.
     */
    private final Map<String, Built> indexes = new ConcurrentHashMap<>();
    private final Map<Long, Restrictions> restrictionsByUser = new ConcurrentHashMap<>();

    @Autowired
    public LocalLibrary(AuthenticationService authenticationService, UserContentRestrictionRepository restrictionRepository,
                        TransactionTemplate tx) {
        this(authenticationService, restrictionRepository, tx, Clock.systemUTC());
    }

    LocalLibrary(AuthenticationService authenticationService, UserContentRestrictionRepository restrictionRepository,
                 TransactionTemplate tx, Clock clock) {
        this.authenticationService = authenticationService;
        this.restrictionRepository = restrictionRepository;
        this.readOnlyTx = new TransactionTemplate(tx.getTransactionManager());
        this.readOnlyTx.setReadOnly(true);
        this.clock = clock;
    }

    /**
     * Not @Transactional: a cache hit must not borrow a database connection (the pool has 5);
     * a miss opens a read-only transaction just for the build.
     */
    public OwnershipIndex indexForCurrentUser() {
        BookLoreUser user = authenticationService.getAuthenticatedUser();
        return indexFor(user == null ? null : user.getId(), visibleLibraries(user));
    }

    /**
     * What one user may see, for callers that are not that user: the acquisition queue judges each
     * requester by their own libraries and restrictions (hl-67n.44), so a book in a library the
     * requester cannot see does not count as theirs.
     */
    public record UserScope(long userId, boolean admin, Set<Long> libraries) {
        Optional<Set<Long>> visible() {
            return admin ? Optional.empty() : Optional.of(libraries);
        }
    }

    /** The scope of each of these users; users that do not exist are left out. */
    public Map<Long, UserScope> scopesOf(Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        Set<Long> ids = new HashSet<>(userIds);
        return readOnlyTx.execute(status -> {
            Map<Long, Boolean> admin = new HashMap<>();
            for (Object[] r : em.createQuery("SELECT u.id, p.permissionAdmin FROM BookLoreUserEntity u LEFT JOIN u.permissions p"
                    + " WHERE u.id IN :ids", Object[].class).setParameter("ids", ids).getResultList()) {
                admin.put((Long) r[0], Boolean.TRUE.equals(r[1]));
            }
            Map<Long, Set<Long>> libraries = new HashMap<>();
            for (Object[] r : em.createQuery("SELECT u.id, l.id FROM BookLoreUserEntity u JOIN u.libraries l WHERE u.id IN :ids",
                    Object[].class).setParameter("ids", ids).getResultList()) {
                libraries.computeIfAbsent((Long) r[0], k -> new HashSet<>()).add((Long) r[1]);
            }
            Map<Long, UserScope> out = new HashMap<>();
            admin.forEach((id, isAdmin) -> out.put(id, new UserScope(id, isAdmin, libraries.getOrDefault(id, Set.of()))));
            return out;
        });
    }

    public OwnershipIndex indexFor(UserScope scope) {
        return indexFor(scope.userId(), scope.visible());
    }

    private OwnershipIndex indexFor(Long userId, Optional<Set<Long>> libraries) {
        Instant now = clock.instant();
        Restrictions restrictions = restrictionsFor(userId, libraries, now);
        String key = scopeKey(libraries) + restrictions.key();
        Built hit = indexes.get(key);
        if (hit != null && hit.at().plus(INDEX_TTL).isAfter(now)) {
            return hit.index();
        }
        // Two requests missing at once both build; harmless, and simpler than a lock.
        OwnershipIndex built = readOnlyTx.execute(status -> new OwnershipIndex(booksIn(libraries, restrictions.list()), true));
        indexes.put(key, new Built(built, now));
        return built;
    }

    /**
     * Every library, no restrictions: for callers that are not a user, such as an acquisition tool
     * asking which queued books are already here (hl-67n.44). Shares the admins' cached index.
     */
    public OwnershipIndex indexForAllLibraries() {
        Instant now = clock.instant();
        String key = scopeKey(Optional.empty());
        Built hit = indexes.get(key);
        if (hit != null && hit.at().plus(INDEX_TTL).isAfter(now)) {
            return hit.index();
        }
        OwnershipIndex built = readOnlyTx.execute(status -> new OwnershipIndex(booksIn(Optional.empty(), List.of()), true));
        indexes.put(key, new Built(built, now));
        return built;
    }

    /** Drops every cached index once the current transaction commits (or now, outside one). */
    public void invalidate() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // Clearing before commit would let a concurrent request rebuild from the old rows.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    indexes.clear();
                }
            });
        } else {
            indexes.clear();
        }
    }

    /** Upstream exempts admins from content restrictions; so does this. */
    private Restrictions restrictionsFor(Long userId, Optional<Set<Long>> libraries, Instant now) {
        if (userId == null || libraries.isEmpty()) {
            return new Restrictions(List.of(), "", now);
        }
        Restrictions hit = restrictionsByUser.get(userId);
        if (hit != null && hit.at().plus(INDEX_TTL).isAfter(now)) {
            return hit;
        }
        List<UserContentRestrictionEntity> list = readOnlyTx.execute(status -> restrictionRepository.findByUserId(userId));
        Restrictions fresh = new Restrictions(list, restrictionKey(list), now);
        restrictionsByUser.put(userId, fresh);
        return fresh;
    }

    /** Users with the same restrictions (and libraries) share an index. */
    static String restrictionKey(List<UserContentRestrictionEntity> list) {
        if (list.isEmpty()) {
            return "";
        }
        return "|" + list.stream()
                .map(r -> r.getRestrictionType() + ":" + r.getMode() + ":" + r.getValue().toLowerCase(Locale.ROOT))
                .sorted().toList();
    }

    static String scopeKey(Optional<Set<Long>> libraries) {
        return libraries.map(ids -> new TreeSet<>(ids).toString()).orElse("all");
    }

    @Transactional(readOnly = true)
    public List<LocalBook> booksFor(BookLoreUser user) {
        boolean restricted = user != null && user.getId() != null && visibleLibraries(user).isPresent();
        return booksFor(user, restricted ? restrictionRepository.findByUserId(user.getId()) : List.of());
    }

    private List<LocalBook> booksFor(BookLoreUser user, List<UserContentRestrictionEntity> restrictions) {
        return booksIn(visibleLibraries(user), restrictions);
    }

    private List<LocalBook> booksIn(Optional<Set<Long>> libraries, List<UserContentRestrictionEntity> restrictions) {
        if (libraries.isPresent() && libraries.get().isEmpty()) {
            return List.of();
        }
        Set<Long> allowed = restrictions.isEmpty() ? null : allowedBookIds(libraries, restrictions);
        String scope = libraries.isPresent() ? " AND b.library.id IN :libs" : "";
        String alive = " AND (b.deleted IS NULL OR b.deleted = false)";

        var rows = em.createQuery("SELECT b.id, m.title, m.seriesName, m.seriesNumber, m.isbn13, m.isbn10, m.hardcoverBookId, m.asin"
                + " FROM BookEntity b JOIN b.metadata m WHERE 1 = 1" + scope + alive, Object[].class);
        var authors = em.createQuery("SELECT b.id, a.name FROM BookEntity b JOIN b.metadata m JOIN m.authors a WHERE 1 = 1"
                + scope + alive, Object[].class);
        var files = em.createQuery("SELECT f.book.id, f.bookType FROM BookFileEntity f JOIN f.book b"
                + " WHERE f.isBookFormat = true" + scope + alive, Object[].class);
        libraries.ifPresent(ids -> {
            rows.setParameter("libs", ids);
            authors.setParameter("libs", ids);
            files.setParameter("libs", ids);
        });

        Map<Long, List<String>> authorsByBook = new HashMap<>();
        for (Object[] r : authors.getResultList()) {
            authorsByBook.computeIfAbsent((Long) r[0], k -> new ArrayList<>()).add((String) r[1]);
        }
        Map<Long, Set<String>> formatsByBook = new HashMap<>();
        for (Object[] r : files.getResultList()) {
            String format = r[1] == BookFileType.AUDIOBOOK ? "AUDIOBOOK" : "EBOOK";
            formatsByBook.computeIfAbsent((Long) r[0], k -> new TreeSet<>()).add(format);
        }
        List<LocalBook> out = new ArrayList<>();
        for (Object[] r : rows.getResultList()) {
            long id = (Long) r[0];
            if (allowed != null && !allowed.contains(id)) {
                continue;
            }
            Set<String> isbns = new HashSet<>();
            if (r[4] != null) isbns.add((String) r[4]);
            if (r[5] != null) isbns.add((String) r[5]);
            out.add(new LocalBook(id, (String) r[1], authorsByBook.getOrDefault(id, List.of()), (String) r[2], (Float) r[3],
                    isbns, (String) r[6], formatsByBook.getOrDefault(id, Set.of()), (String) r[7]));
        }
        return out;
    }

    /** Ids of the books in scope that the user's restrictions leave visible, by upstream's own rules. */
    private Set<Long> allowedBookIds(Optional<Set<Long>> libraries, List<UserContentRestrictionEntity> restrictions) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> q = cb.createQuery(Long.class);
        Root<BookEntity> b = q.from(BookEntity.class);
        List<Predicate> where = new ArrayList<>();
        where.add(ContentRestrictionSpecification.from(restrictions).toPredicate(b, q, cb));
        libraries.ifPresent(ids -> where.add(b.get("library").get("id").in(ids)));
        q.select(b.get("id")).where(where.toArray(Predicate[]::new));
        return new HashSet<>(em.createQuery(q).getResultList());
    }

    /** Empty optional = all libraries (admin). */
    static Optional<Set<Long>> visibleLibraries(BookLoreUser user) {
        if (user == null) {
            return Optional.of(Set.of());
        }
        if (user.getPermissions() != null && user.getPermissions().isAdmin()) {
            return Optional.empty();
        }
        Set<Long> ids = new HashSet<>();
        if (user.getAssignedLibraries() != null) {
            for (Library l : user.getAssignedLibraries()) {
                ids.add(l.getId());
            }
        }
        return Optional.of(ids);
    }
}
