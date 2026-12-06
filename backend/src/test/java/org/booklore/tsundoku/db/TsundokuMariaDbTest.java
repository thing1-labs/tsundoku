package org.booklore.tsundoku.db;

import java.util.Set;
import org.booklore.model.enums.MetadataProvider;
import org.booklore.model.dto.BookMetadata;
import org.booklore.tsundoku.matching.MatchReviewService;
import org.booklore.tsundoku.matching.MatchRejections;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.Catalog;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.booklore.BookloreApplication;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.dto.Library;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.entity.BookLoreUserEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.model.entity.LibraryEntity;
import org.booklore.model.entity.LibraryPathEntity;
import org.booklore.model.entity.UserBookProgressEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.repository.BookRepository;
import org.booklore.service.task.TaskCronService;
import org.booklore.tsundoku.authors.AuthorDuplicateFinder;
import org.booklore.tsundoku.authors.AuthorDuplicateService;
import org.booklore.tsundoku.authors.AuthorInfoQueries;
import org.booklore.tsundoku.bookdrop.ImportDestinationService;
import org.booklore.tsundoku.bookdrop.ImportDestinations;
import org.booklore.tsundoku.integration.DeliveryEntity;
import org.booklore.tsundoku.integration.DeliveryRepository;
import org.booklore.model.entity.BookdropFileEntity;
import org.booklore.tsundoku.catalog.CatalogCacheEntity;
import org.booklore.tsundoku.catalog.CatalogCachePruner;
import org.booklore.tsundoku.catalog.CatalogCacheRepository;
import org.booklore.tsundoku.config.TsundokuSchemaMigrator;
import org.booklore.tsundoku.discovery.CatalogLinkEntity;
import org.booklore.tsundoku.discovery.CatalogLinkRepository;
import org.booklore.tsundoku.discovery.CatalogLinkService;
import org.booklore.tsundoku.discovery.LocalBook;
import org.booklore.model.entity.CategoryEntity;
import org.booklore.model.entity.UserContentRestrictionEntity;
import org.booklore.model.enums.ContentRestrictionMode;
import org.booklore.model.enums.ContentRestrictionType;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.booklore.tsundoku.editions.EditionDismissalEntity;
import org.booklore.tsundoku.integration.AcquisitionService;
import org.booklore.tsundoku.integration.IntegrationDtos;
import org.booklore.tsundoku.editions.EditionDismissalRepository;
import org.booklore.tsundoku.editions.EditionMergeService;
import org.booklore.tsundoku.state.TsundokuState;
import org.booklore.tsundoku.wants.WantEntity;
import org.booklore.tsundoku.wants.WantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;

/**
 * The fork against a real MariaDB: upstream's migrations and ours on an empty database, then the
 * fork's tables, its MariaDB-only SQL and its queries. The other tests use H2, which accepts things
 * MariaDB rejects and the other way round.
 *
 * <p>Runs only when {@code TSUNDOKU_TEST_DB_URL} points at a throwaway MariaDB
 * ({@code tsundoku-ci --db} starts one). User and password come from
 * {@code TSUNDOKU_TEST_DB_USER} / {@code TSUNDOKU_TEST_DB_PASSWORD}.
 */
@EnabledIfEnvironmentVariable(named = "TSUNDOKU_TEST_DB_URL", matches = ".+")
@SpringBootTest(classes = BookloreApplication.class)
@TestPropertySource(properties = {
        "app.path-config=build/tmp/test-config",
        "app.bookdrop-folder=build/tmp/test-bookdrop",
        "spring.main.allow-bean-definition-overriding=true",
        "spring.task.scheduling.enabled=false",
        "app.task.scan-library-cron=*/1 * * * * *",
        "app.task.process-bookdrop-cron=*/1 * * * * *",
        "app.features.oidc-enabled=false"
})
@Import(TsundokuMariaDbTest.TestConfig.class)
class TsundokuMariaDbTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TSUNDOKU_TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("TSUNDOKU_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("TSUNDOKU_TEST_DB_PASSWORD"));
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        TaskCronService taskCronService() {
            return mock(TaskCronService.class);
        }
    }

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private WantRepository wants;
    @Autowired
    private CatalogLinkRepository links;
    @Autowired
    private CatalogLinkService linkService;
    @Autowired
    private CatalogCacheRepository cache;
    @Autowired
    private AuthorInfoQueries authorQueries;
    @Autowired
    private AuthorDuplicateService authorDuplicates;
    @Autowired
    private CatalogCachePruner cachePruner;
    @Autowired
    private EditionDismissalRepository dismissals;
    @Autowired
    private TsundokuState state;
    @Autowired
    private LocalLibrary localLibrary;
    @Autowired
    private AcquisitionService acquisition;
    @Autowired
    private EditionMergeService mergeService;
    @Autowired
    private BookRepository bookRepository;
    @Autowired
    private ImportDestinationService destinations;
    @Autowired
    private DeliveryRepository deliveryRows;

    // ---- migrations ------------------------------------------------------------------------------

    @Test
    void everyForkMigrationIsRecordedAsApplied() {
        List<String> applied = jdbc.queryForList(
                "SELECT version FROM tsundoku_schema_history WHERE success = 1 AND version IS NOT NULL AND version <> '0'"
                        + " ORDER BY installed_rank", String.class);
        List<String> shipped = new ArrayList<>();
        for (int v = 1; migrationFile(v) != null; v++) {
            shipped.add(String.valueOf(v));
        }

        assertThat(shipped).isNotEmpty();
        assertThat(applied).isEqualTo(shipped);
    }

    @Test
    void startingAgainAppliesNothingAndDoesNotFail() {
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_schema_history", Integer.class);

        assertThatCode(() -> new TsundokuSchemaMigrator(dataSource)).doesNotThrowAnyException();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_schema_history", Integer.class)).isEqualTo(before);
    }

    /** V1 changes an upstream table, so it has to survive upstream adding the same column later. */
    @Test
    void theMigrationThatChangesAnUpstreamTableCanRunTwice() {
        ResourceDatabasePopulator again = new ResourceDatabasePopulator(new ClassPathResource(migrationFile(1)));

        assertThatCode(() -> again.execute(dataSource)).doesNotThrowAnyException();
    }

    @Test
    @SuppressWarnings("unchecked")
    void everyTableCombineMovesRowsInStillHasABookIdColumn() {
        List<String> tables = (List<String>) ReflectionTestUtils.getField(EditionMergeService.class, "FOLLOW_THE_BOOK_TABLES");

        assertThat(tables).isNotEmpty();
        for (String table : tables) {
            Integer columns = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.columns"
                    + " WHERE table_schema = DATABASE() AND table_name = ? AND column_name = 'book_id'", Integer.class, table);
            assertThat(columns).as("table %s, column book_id", table).isEqualTo(1);
        }
    }

    // ---- fork tables -----------------------------------------------------------------------------

    @Test
    void aWantIsStoredAndReadBack() {
        long user = inTransaction(() -> user("want-roundtrip").getId());

        WantEntity saved = wants.save(want(user, "hardcover:100"));
        WantEntity read = wants.findByUserIdAndCatalogId(user, "hardcover:100").orElseThrow();

        assertThat(read.getId()).isEqualTo(saved.getId());
        assertThat(read.getTitle()).isEqualTo("A Wanted Book");
        assertThat(read.getStatus()).isEqualTo(WantEntity.Status.WANTED);
        assertThat(read.getFormats()).isEqualTo(WantEntity.Formats.ANY);
        assertThat(read.getOrigin()).isEqualTo(WantEntity.Origin.MANUAL);
        assertThat(read.getSeriesPosition()).isEqualTo(2.5f);
        assertThat(wants.findByUserIdOrderByCreatedAtDesc(user)).hasSize(1);
        assertThat(wants.findByCatalogIdIn(List.of("hardcover:100", "hardcover:none"))).extracting(WantEntity::getUserId).contains(user);
    }

    @Test
    void theSameUserCannotWantTheSameBookTwice() {
        long user = inTransaction(() -> user("want-twice").getId());
        wants.save(want(user, "hardcover:200"));

        assertThatThrownBy(() -> wants.saveAndFlush(want(user, "hardcover:200")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deletingAUserRemovesTheirWantsAndClearsTheirDecisions() {
        long requester = inTransaction(() -> user("want-requester").getId());
        long leaver = inTransaction(() -> user("want-leaver").getId());
        long admin = inTransaction(() -> user("want-admin").getId());
        wants.save(want(leaver, "hardcover:300"));
        WantEntity decided = want(requester, "hardcover:301");
        decided.setStatus(WantEntity.Status.DECLINED);
        decided.setDecidedBy(admin);
        decided.setDecidedAt(Instant.now());
        long decidedId = wants.save(decided).getId();

        inTransaction(() -> jdbc.update("DELETE FROM users WHERE id IN (?, ?)", leaver, admin));

        assertThat(wants.findByUserIdOrderByCreatedAtDesc(leaver)).isEmpty();
        WantEntity kept = wants.findById(decidedId).orElseThrow();
        assertThat(kept.getStatus()).isEqualTo(WantEntity.Status.DECLINED);
        assertThat(kept.getDecidedBy()).isNull();
    }

    @Test
    void aCatalogLinkIsStoredPerKindAndLocalKey() {
        String key = "series-" + UUID.randomUUID();
        links.save(CatalogLinkEntity.builder().kind(CatalogLinkEntity.Kind.SERIES).localKey(key)
                .catalogId("hardcover:1859").catalogName("The Laundry Files").chosenByUser(true).linkedAt(Instant.now()).build());
        links.save(CatalogLinkEntity.builder().kind(CatalogLinkEntity.Kind.AUTHOR).localKey(key)
                .catalogId(null).linkedAt(Instant.now()).build());

        assertThat(links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.SERIES, List.of(key)))
                .singleElement().satisfies(link -> {
                    assertThat(link.getCatalogId()).isEqualTo("hardcover:1859");
                    assertThat(link.isChosenByUser()).isTrue();
                });
        assertThat(links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.AUTHOR, List.of(key)))
                .singleElement().satisfies(link -> assertThat(link.getCatalogId()).isNull());
        assertThat(links.findByKindAndCatalogIdIn(CatalogLinkEntity.Kind.SERIES, List.of("hardcover:1859")))
                .extracting(CatalogLinkEntity::getLocalKey).contains(key);
    }

    @Test
    void aLargeCachedPageWithNonLatinTextSurvivesTheRoundTrip() {
        String key = "test:" + UUID.randomUUID();
        String payload = "{\"title\":\"Дженнифер Морг 📚\",\"filler\":\"" + "x".repeat(200_000) + "\"}";

        cache.save(new CatalogCacheEntity(key, payload, Instant.now()));

        assertThat(cache.findById(key).orElseThrow().getPayload()).isEqualTo(payload);
    }

    @Test
    void aNotFoundRowWithAnEmptyPayloadIsAccepted() {
        // the column is NOT NULL; MariaDB must take the empty string the cache uses for "not found"
        String key = "test:missing:" + UUID.randomUUID();
        cache.save(new CatalogCacheEntity(key, "", Instant.now()));
        assertThat(cache.findById(key).orElseThrow().getPayload()).isEmpty();
    }

    @Test
    void thePruneDeletesOnlyRowsOlderThanNinetyDaysAndCommits() {
        String old = "test:old:" + UUID.randomUUID();
        String recent = "test:recent:" + UUID.randomUUID();
        cache.save(new CatalogCacheEntity(old, "{}", Instant.now().minus(java.time.Duration.ofDays(91))));
        cache.save(new CatalogCacheEntity(recent, "{}", Instant.now().minus(java.time.Duration.ofDays(89))));

        assertThat(cachePruner.prune()).isGreaterThanOrEqualTo(1);

        // read through JDBC, outside any JPA session, so only a committed delete counts
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_catalog_cache WHERE cache_key = ?", Integer.class, old)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_catalog_cache WHERE cache_key = ?", Integer.class, recent)).isOne();
    }

    @Test
    void aDismissedPairIsRememberedUntilOneOfTheBooksIsDeleted(@TempDir Path folder) {
        long[] pair = inTransaction(() -> {
            LibraryEntity library = library("dismiss", folder);
            return new long[]{book(library, "One", BookFileType.EPUB, "one.epub").getId(),
                    book(library, "Two", BookFileType.AUDIOBOOK, "two.m4b").getId()};
        });
        long low = Math.min(pair[0], pair[1]);
        long high = Math.max(pair[0], pair[1]);
        dismissals.save(EditionDismissalEntity.builder().bookLowId(low).bookHighId(high).createdAt(Instant.now()).build());

        assertThat(dismissals.existsByBookLowIdAndBookHighId(low, high)).isTrue();
        assertThat(dismissals.existsByBookLowIdAndBookHighId(high, low)).isFalse();

        // the pair goes away with either book
        inTransaction(() -> jdbc.update("DELETE FROM book WHERE id = ?", high));
        assertThat(dismissals.existsByBookLowIdAndBookHighId(low, high)).isFalse();
    }

    /** Called with no transaction open, as the scheduled author sweep does. */
    @Test
    void aStoredValueCanBeSetReadAndOverwritten() {
        String name = "test." + UUID.randomUUID();

        assertThat(state.get(name)).isEmpty();
        state.set(name, "41");
        state.set(name, "42");

        assertThat(state.get(name)).contains("42");
        assertThat(state.getLong(name)).contains(42L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_state WHERE name = ?", Integer.class, name)).isEqualTo(1);
    }

    // ---- queries ---------------------------------------------------------------------------------

    @Test
    void aLibrarySeriesIsOnlyAnsweredForSomeoneWhoCanSeeOneOfItsBooks(@TempDir Path folder) {
        String series = "Scope Check " + UUID.randomUUID();
        record Fixture(long libraryA, long libraryB) {
        }
        Fixture f = inTransaction(() -> {
            LibraryEntity a = library("series A", folder.resolve("a"));
            LibraryEntity b = library("series B", folder.resolve("b"));
            book(a, "Book One", BookFileType.EPUB, "one.epub").getMetadata().setSeriesName(series);
            BookEntity gone = book(b, "Deleted One", BookFileType.EPUB, "gone.epub");
            gone.getMetadata().setSeriesName(series);
            gone.setDeleted(true);
            return new Fixture(a.getId(), b.getId());
        });
        // remembered, so the lookup answers without asking Hardcover (not set up in tests)
        inTransaction(() -> linkService.chooseSeries(series, "hardcover:1859", "The Laundry Files"));

        assertThat(linkService.series(series, java.util.Optional.of(java.util.Set.of(f.libraryA()))).catalogId()).isEqualTo("hardcover:1859");
        assertThat(linkService.series(series, java.util.Optional.empty()).catalogId()).isEqualTo("hardcover:1859");
        // library B has only a deleted copy
        assertThatThrownBy(() -> linkService.series(series, java.util.Optional.of(java.util.Set.of(f.libraryB()))))
                .isInstanceOf(org.booklore.exception.APIException.class);
    }

    @Test
    void seriesNamesComeOncePerSeriesBiggestFirstWithoutDeletedBooks(@TempDir Path folder) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String big = "Big " + tag, small = "small " + tag, gone = "Gone " + tag;
        inTransaction(() -> {
            LibraryEntity lib = library("names " + tag, folder.resolve("n"));
            book(lib, "B1", BookFileType.EPUB, "b1.epub").getMetadata().setSeriesName(big);
            book(lib, "B2", BookFileType.EPUB, "b2.epub").getMetadata().setSeriesName(big.toLowerCase());
            book(lib, "B3", BookFileType.AUDIOBOOK, "b3.m4b").getMetadata().setSeriesName(big);
            book(lib, "S1", BookFileType.EPUB, "s1.epub").getMetadata().setSeriesName(small);
            BookEntity deleted = book(lib, "G1", BookFileType.EPUB, "g1.epub");
            deleted.getMetadata().setSeriesName(gone);
            deleted.setDeleted(true);
            return null;
        });

        List<String> mine = linkService.seriesNamesByBookCount().stream().filter(n -> n.contains(tag)).toList();

        assertThat(mine).hasSize(2);
        assertThat(mine.getFirst()).isEqualToIgnoringCase(big);
        assertThat(mine.get(1)).isEqualTo(small);
    }

    @Test
    void theAuthorInfoQueriesFindEmptyUnlockedBiosAndUnlockedPhotos() {
        record Ids(long empty, long blank, long written, long locked) {
        }
        Ids ids = inTransaction(() -> {
            org.booklore.model.entity.AuthorEntity empty = authorRow("Info Empty " + UUID.randomUUID(), null, false, false);
            org.booklore.model.entity.AuthorEntity blank = authorRow("Info Blank " + UUID.randomUUID(), "   ", false, true);
            org.booklore.model.entity.AuthorEntity written = authorRow("Info Written " + UUID.randomUUID(), "A bio.", false, false);
            org.booklore.model.entity.AuthorEntity locked = authorRow("Info Locked " + UUID.randomUUID(), null, true, true);
            return new Ids(empty.getId(), blank.getId(), written.getId(), locked.getId());
        });

        assertThat(authorQueries.idsMissingDescription()).contains(ids.empty(), ids.blank()).doesNotContain(ids.written(), ids.locked());
        assertThat(authorQueries.idsWithUnlockedPhoto()).contains(ids.empty(), ids.written()).doesNotContain(ids.blank(), ids.locked());
        assertThat(authorQueries.newestId()).isGreaterThanOrEqualTo(ids.locked());
    }

    @Test
    void duplicateAuthorsAreFoundCombinedWithTheirLinkAndDismissedForGood() {
        String tag = "Qx" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        record Ids(long keep, long other, long a, long b) {
        }
        Ids ids = inTransaction(() -> new Ids(
                authorRow(tag + " Testerson", null, false, false).getId(),
                authorRow("Testerson, " + tag, "A bio.", false, false).getId(),
                authorRow(tag + " Zeta Lindqvist", null, false, false).getId(),
                authorRow(tag + " Lindqvist", null, false, false).getId()));
        links.save(CatalogLinkEntity.builder().kind(CatalogLinkEntity.Kind.AUTHOR).localKey(String.valueOf(ids.other()))
                .catalogId("hardcover:99").catalogName("Testerson").chosenByUser(true).linkedAt(Instant.now()).build());

        List<AuthorDuplicateFinder.Group> before = authorDuplicates.suggestions().stream()
                .filter(g -> g.authors().stream().anyMatch(a -> a.name().contains(tag))).toList();
        assertThat(before).extracting(AuthorDuplicateFinder.Group::reason)
                .containsExactly(AuthorDuplicateFinder.Reason.SAME_NAME, AuthorDuplicateFinder.Reason.MIDDLE_NAME);

        authorDuplicates.merge(ids.keep(), List.of(ids.other()));
        authorDuplicates.dismiss(List.of(ids.a(), ids.b()));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM author WHERE id = ?", Long.class, ids.other())).isZero();
        assertThat(jdbc.queryForObject("SELECT description FROM author WHERE id = ?", String.class, ids.keep())).isEqualTo("A bio.");
        assertThat(links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.AUTHOR, List.of(String.valueOf(ids.keep()), String.valueOf(ids.other()))))
                .singleElement().satisfies(l -> {
                    assertThat(l.getLocalKey()).isEqualTo(String.valueOf(ids.keep()));
                    assertThat(l.getCatalogId()).isEqualTo("hardcover:99");
                });
        assertThat(authorDuplicates.suggestions()).noneMatch(g -> g.authors().stream().anyMatch(a -> a.name().contains(tag)));

        // A dismissal goes with its author. In a transaction: the pool does not auto-commit.
        inTransaction(() -> jdbc.update("DELETE FROM author WHERE id = ?", ids.b()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_author_dismissal WHERE author_low_id = ? OR author_high_id = ?",
                Long.class, ids.b(), ids.b())).isZero();
    }

    private org.booklore.model.entity.AuthorEntity authorRow(String name, String description, boolean descriptionLocked, boolean photoLocked) {
        org.booklore.model.entity.AuthorEntity a = new org.booklore.model.entity.AuthorEntity();
        a.setName(name);
        a.setDescription(description);
        a.setDescriptionLocked(descriptionLocked);
        a.setPhotoLocked(photoLocked);
        entityManager.persist(a);
        entityManager.flush();
        return a;
    }

    @Test
    void ownershipOnlyCountsBooksInLibrariesTheUserIsAssignedTo(@TempDir Path folder) {
        record Fixture(long libraryA, long libraryB, long inA, long inB, long deletedInA) {
        }
        Fixture f = inTransaction(() -> {
            LibraryEntity a = library("scope A", folder.resolve("a"));
            LibraryEntity b = library("scope B", folder.resolve("b"));
            BookEntity inA = book(a, "Book In A", BookFileType.EPUB, "a.epub");
            BookEntity inB = book(b, "Book In B", BookFileType.AUDIOBOOK, "b.m4b");
            BookEntity deleted = book(a, "Deleted In A", BookFileType.EPUB, "d.epub");
            deleted.setDeleted(true);
            return new Fixture(a.getId(), b.getId(), inA.getId(), inB.getId(), deleted.getId());
        });

        List<Long> forA = ids(localLibrary.booksFor(dtoUser(false, f.libraryA())));
        List<Long> forB = ids(localLibrary.booksFor(dtoUser(false, f.libraryB())));
        List<Long> forAdmin = ids(localLibrary.booksFor(dtoUser(true)));

        assertThat(forA).contains(f.inA()).doesNotContain(f.inB(), f.deletedInA());
        assertThat(forB).contains(f.inB()).doesNotContain(f.inA(), f.deletedInA());
        assertThat(forAdmin).contains(f.inA(), f.inB()).doesNotContain(f.deletedInA());
        assertThat(localLibrary.booksFor(dtoUser(false))).isEmpty();
        assertThat(localLibrary.booksFor(null)).isEmpty();

        LocalBook audio = localLibrary.booksFor(dtoUser(false, f.libraryB())).stream()
                .filter(book -> book.id() == f.inB()).findFirst().orElseThrow();
        assertThat(audio.title()).isEqualTo("Book In B");
    }

    /** A restricted user's "you own this" markers must not reveal books upstream hides from them (hl-67n.24). */
    @Test
    void ownershipLeavesOutBooksTheUsersContentRestrictionsHide(@TempDir Path folder) {
        record Fixture(long library, long user, long plain, long horror) {
        }
        Fixture f = inTransaction(() -> {
            LibraryEntity lib = library("restricted", folder.resolve("r"));
            BookEntity plain = book(lib, "Plain Book", BookFileType.EPUB, "p.epub");
            BookEntity horror = book(lib, "Scary Book", BookFileType.EPUB, "s.epub");
            CategoryEntity category = CategoryEntity.builder().name("Horror-" + UUID.randomUUID()).build();
            entityManager.persist(category);
            horror.getMetadata().getCategories().add(category);
            BookLoreUserEntity reader = user("restricted-reader");
            entityManager.persist(UserContentRestrictionEntity.builder().user(reader)
                    .restrictionType(ContentRestrictionType.CATEGORY).mode(ContentRestrictionMode.EXCLUDE)
                    .value(category.getName().toLowerCase(java.util.Locale.ROOT)).build());
            entityManager.flush();
            return new Fixture(lib.getId(), reader.getId(), plain.getId(), horror.getId());
        });

        BookLoreUser restricted = withId(dtoUser(false, f.library()), f.user());
        assertThat(ids(localLibrary.booksFor(restricted))).contains(f.plain()).doesNotContain(f.horror());
        // admins are exempt, as upstream's browsing makes them
        assertThat(ids(localLibrary.booksFor(withId(dtoUser(true), f.user())))).contains(f.plain(), f.horror());
        // another user in the same library without restrictions sees both
        assertThat(ids(localLibrary.booksFor(dtoUser(false, f.library())))).contains(f.plain(), f.horror());
    }

    @Test
    void theAcquisitionQueueJudgesEachRequesterByTheirOwnLibraries(@TempDir Path folder) {
        // Jarod, 11-30: a book in Library B that a Library A user cannot see is not theirs, but it
        // is not a download either: the admin approves a local copy instead (hl-67n.44)
        long n = Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L);
        String inB = "hardcover:" + n, inA = "hardcover:" + (n + 1), nowhere = "hardcover:" + (n + 2);
        inTransaction(() -> {
            LibraryEntity a = library("queue A", folder.resolve("a"));
            LibraryEntity b = library("queue B", folder.resolve("b"));
            book(b, "Only In B", BookFileType.EPUB, "b.epub").getMetadata().setHardcoverBookId(String.valueOf(n));
            book(a, "Already In A", BookFileType.EPUB, "a.epub").getMetadata().setHardcoverBookId(String.valueOf(n + 1));
            BookLoreUserEntity alice = user("queue-alice");
            alice.getLibraries().add(a);
            for (String id : List.of(inB, inA, nowhere)) {
                entityManager.persist(WantEntity.builder().userId(alice.getId()).catalogId(id).title("Wanted " + id)
                        .formats(WantEntity.Formats.EBOOK).status(WantEntity.Status.QUEUED).decidedAt(Instant.now()).build());
            }
            entityManager.flush();
            return null;
        });
        localLibrary.invalidate();

        assertThat(acquisition.feed().books()).extracting(IntegrationDtos.QueuedBook::id)
                .contains(nowhere)
                .as("in a library Alice can see: done; in one she cannot: a copy, not a download")
                .doesNotContain(inA, inB);
    }

    @Test
    void aDeliveryGoesToTheRequestersLibraryAndTheFolderHoldingItsFormat(@TempDir Path folder) {
        record Fixture(long main, long theirs, long audioPath, long mainPath, long alice, long delivered, long plain) {
        }
        String catalogId = "hardcover:" + Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        Fixture f = inTransaction(() -> {
            LibraryEntity main = library("main", folder.resolve("main"));
            LibraryEntity theirs = library("theirs", folder.resolve("ebooks"));
            LibraryPathEntity audio = LibraryPathEntity.builder().library(theirs).path(folder.resolve("audio").toString()).build();
            entityManager.persist(audio);
            theirs.getLibraryPaths().add(audio);
            book(theirs, "An Ebook", BookFileType.EPUB, "e.epub");
            book(theirs, "An Audiobook", BookFileType.AUDIOBOOK, "a.m4b").setLibraryPath(audio);
            BookLoreUserEntity alice = user("dest-alice");
            alice.getLibraries().add(theirs);
            entityManager.persist(WantEntity.builder().userId(alice.getId()).catalogId(catalogId).title("Wanted")
                    .formats(WantEntity.Formats.AUDIOBOOK).status(WantEntity.Status.QUEUED).decidedAt(Instant.now()).build());
            BookdropFileEntity delivered = BookdropFileEntity.builder().fileName(tag + ".m4b").filePath("/nowhere/" + tag + ".m4b")
                    .status(BookdropFileEntity.Status.PENDING_REVIEW).build();
            BookdropFileEntity plain = BookdropFileEntity.builder().fileName(tag + ".epub").filePath("/nowhere/" + tag + ".epub")
                    .status(BookdropFileEntity.Status.PENDING_REVIEW).build();
            entityManager.persist(delivered);
            entityManager.persist(plain);
            entityManager.flush();
            return new Fixture(main.getId(), theirs.getId(), audio.getId(), main.getLibraryPaths().getFirst().getId(),
                    alice.getId(), delivered.getId(), plain.getId());
        });
        inTransaction(() -> deliveryRows.save(new DeliveryEntity(tag + ".m4b", catalogId, Instant.now(), null)));
        destinations.setMainLibrary(f.main());
        destinations.setRequestLibrary(f.alice(), f.theirs());

        assertThat(destinations.mainLibrary()).contains(f.main());
        assertThat(destinations.requestLibrary(f.alice())).contains(f.theirs());
        assertThatThrownBy(() -> destinations.setRequestLibrary(f.alice(), f.main())).as("not one of hers")
                .isInstanceOf(org.booklore.exception.APIException.class);
        assertThat(destinations.destinations()).filteredOn(d -> d.fileId() == f.delivered() || d.fileId() == f.plain())
                .containsExactlyInAnyOrder(
                        new ImportDestinationService.FileDestination(f.delivered(), f.theirs(), f.audioPath(), true, ImportDestinations.Why.REQUESTED),
                        new ImportDestinationService.FileDestination(f.plain(), f.main(), f.mainPath(), false, ImportDestinations.Why.MAIN));

        destinations.setRequestLibrary(f.alice(), null);
        assertThat(destinations.requestLibrary(f.alice())).isEmpty();
    }

    private static BookLoreUser withId(BookLoreUser user, long id) {
        user.setId(id);
        return user;
    }

    @Test
    void combineMovesTheAudiobookFilesAndReadingProgressOntoTheEbookBook(@TempDir Path folder) {
        record Fixture(long ebook, long audiobook, long user) {
        }
        Fixture f = inTransaction(() -> {
            LibraryEntity library = library("combine", folder);
            BookEntity ebook = book(library, "The Atrocity Archives", BookFileType.EPUB, "atrocity.epub");
            BookEntity audiobook = book(library, "The Atrocity Archives", BookFileType.AUDIOBOOK, "atrocity.m4b");
            audiobook.getMetadata().setNarrator("Gideon Emery");
            BookLoreUserEntity user = user("combine-listener");
            UserBookProgressEntity progress = new UserBookProgressEntity();
            progress.setUser(user);
            progress.setBook(audiobook);
            entityManager.persist(progress);
            return new Fixture(ebook.getId(), audiobook.getId(), user.getId());
        });

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(dtoUser(true), null, List.of()));
        try {
            mergeService.combine(f.ebook(), f.audiobook());
        } finally {
            SecurityContextHolder.clearContext();
        }

        inTransaction(() -> {
            BookEntity ebook = bookRepository.findByIdWithBookFiles(f.ebook()).orElseThrow();
            assertThat(ebook.getBookFiles()).extracting(BookFileEntity::getBookType)
                    .containsExactlyInAnyOrder(BookFileType.EPUB, BookFileType.AUDIOBOOK);
            assertThat(ebook.getBookFiles()).allSatisfy(file -> assertThat(file.getFullFilePath()).exists());
            assertThat(ebook.getMetadata().getNarrator()).isEqualTo("Gideon Emery");
            assertThat(bookRepository.findByIdWithBookFiles(f.audiobook())).isEmpty();
            List<Long> progressBooks = entityManager.createQuery(
                            "SELECT p.book.id FROM UserBookProgressEntity p WHERE p.user.id = :u", Long.class)
                    .setParameter("u", f.user()).getResultList();
            assertThat(progressBooks).containsExactly(f.ebook());
            return null;
        });
    }

    @Test
    void theTitleSortPatternDropsLeadingPunctuationOnly() {
        // the sort runs REGEXP_REPLACE in MariaDB (TitleSort, hl-67n.33): check its pattern there, not in Java
        java.util.function.Function<String, String> sortKey = t -> jdbc.queryForObject(
                "SELECT REGEXP_REPLACE(?, ?, '')", String.class, t, org.booklore.tsundoku.browse.TitleSort.LEADING_PUNCTUATION);

        assertThat(sortKey.apply("\"Repent, Harlequin!\" Said the Ticktockman")).isEqualTo("Repent, Harlequin!\" Said the Ticktockman");
        assertThat(sortKey.apply("\u201cThe Fifth Season\u201d")).isEqualTo("The Fifth Season\u201d");
        assertThat(sortKey.apply("\u00bfQui\u00e9n?")).isEqualTo("Qui\u00e9n?");
        assertThat(sortKey.apply("...And Then There Were None")).isEqualTo("And Then There Were None");
        assertThat(sortKey.apply("\u00c9mile")).isEqualTo("\u00c9mile");
        assertThat(sortKey.apply("1984")).isEqualTo("1984");
        assertThat(sortKey.apply("Dune")).isEqualTo("Dune");
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static String migrationFile(int version) {
        try {
            for (var resource : new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                    .getResources("classpath:db/tsundoku/V" + version + "__*.sql")) {
                return "db/tsundoku/" + resource.getFilename();
            }
            return null;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Review Matches (hl-67n.22) ------------------------------------------------------------

    @Test
    void reviewMatchesListsSuspectUnmatchedAndRejectedBooks(@TempDir Path folder) {
        record Fixture(long right, long wrong, long gone, long none, long locked) {
        }
        Fixture f = inTransaction(() -> {
            LibraryEntity library = library("review", folder);
            BookEntity right = book(library, "Mort", BookFileType.EPUB, "mort.epub");
            right.getMetadata().setHardcoverBookId("101");
            BookEntity wrong = book(library, "Guards! Guards!", BookFileType.EPUB, "guards.epub");
            wrong.getMetadata().setHardcoverBookId("102");
            BookEntity gone = book(library, "Eric", BookFileType.EPUB, "eric.epub");
            gone.getMetadata().setHardcoverBookId("103");
            BookEntity none = book(library, "Sourcery", BookFileType.EPUB, "sourcery.epub");
            BookEntity locked = book(library, "Pyramids", BookFileType.EPUB, "pyramids.epub");
            locked.getMetadata().setHardcoverBookId("104");
            locked.getMetadata().setHardcoverBookIdLocked(true);
            entityManager.flush();
            return new Fixture(right.getId(), wrong.getId(), gone.getId(), none.getId(), locked.getId());
        });
        CatalogService catalog = mock(CatalogService.class);
        when(catalog.booksByHardcoverIds(any())).thenReturn(List.of(
                hardcoverBook(101, "Mort"), hardcoverBook(102, "Small Gods"), hardcoverBook(104, "Something Else")));
        when(catalog.status()).thenReturn(new CatalogService.Status("hardcover", true, null, null));
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        MatchReviewService review = new MatchReviewService(jdbc, tx, catalog, state);
        MatchRejections rejections = new MatchRejections(jdbc, tx);
        Set<Long> ours = Set.of(f.right(), f.wrong(), f.gone(), f.none(), f.locked());

        review.checkSuspects();
        org.booklore.model.dto.Book sourcery = org.booklore.model.dto.Book.builder().id(f.none()).build();
        rejections.rejected(sourcery, BookMetadata.builder().provider(MetadataProvider.GoodReads)
                .title("Study Guide: Sourcery").build(), "a book about it (summary, guide...)");
        MatchReviewService.Review r = review.review();

        assertThat(r.suspects()).filteredOn(row -> ours.contains(row.bookId()))
                .extracting(MatchReviewService.Row::bookId, MatchReviewService.Row::theirTitle)
                .containsExactlyInAnyOrder(tuple(f.wrong(), "Small Gods"), tuple(f.gone(), null));
        assertThat(r.unmatched()).extracting(MatchReviewService.Row::bookId)
                .filteredOn(ours::contains).containsExactly(f.none());
        assertThat(r.rejected()).filteredOn(row -> ours.contains(row.bookId()))
                .extracting(MatchReviewService.Row::bookId, MatchReviewService.Row::provider, MatchReviewService.Row::theirTitle)
                .containsExactly(tuple(f.none(), "GoodReads", "Study Guide: Sourcery"));
        assertThat(r.suspectsCheckedAt()).isNotNull();

        rejections.accepted(sourcery, BookMetadata.builder().provider(MetadataProvider.GoodReads).title("Sourcery").build());
        assertThat(review.review().rejected()).noneMatch(row -> row.bookId() == f.none());
    }

    private static Catalog.Book hardcoverBook(long id, String title) {
        return new Catalog.Book("hardcover:" + id, title, null, null, null, null, null, null, List.of(), List.of(),
                false, null, null, List.of(), null, List.of(), List.of(), List.of());
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(tx -> work.get());
    }

    private static List<Long> ids(List<LocalBook> books) {
        return books.stream().map(LocalBook::id).toList();
    }

    private static WantEntity want(long userId, String catalogId) {
        return WantEntity.builder().userId(userId).catalogId(catalogId).title("A Wanted Book").authors("An Author")
                .seriesName("A Series").seriesPosition(2.5f).releaseYear(2004).createdAt(Instant.now()).build();
    }

    private static BookLoreUser dtoUser(boolean admin, long... libraryIds) {
        BookLoreUser.UserPermissions permissions = new BookLoreUser.UserPermissions();
        permissions.setAdmin(admin);
        List<Library> libraries = new ArrayList<>();
        for (long id : libraryIds) {
            libraries.add(Library.builder().id(id).build());
        }
        return BookLoreUser.builder().id(1L).permissions(permissions).assignedLibraries(libraries).build();
    }

    private BookLoreUserEntity user(String name) {
        BookLoreUserEntity user = BookLoreUserEntity.builder()
                .username(name + "-" + UUID.randomUUID())
                .passwordHash("not-a-real-hash")
                .isDefaultPassword(false)
                .name(name)
                .build();
        entityManager.persist(user);
        entityManager.flush();
        return user;
    }

    private LibraryEntity library(String name, Path folder) {
        try {
            Files.createDirectories(folder);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        LibraryEntity library = LibraryEntity.builder()
                .name(name + " " + UUID.randomUUID())
                .icon("book")
                .watch(false)
                .formatPriority(new ArrayList<>(List.of(BookFileType.EPUB)))
                .build();
        entityManager.persist(library);
        LibraryPathEntity path = LibraryPathEntity.builder().library(library).path(folder.toString()).build();
        entityManager.persist(path);
        library.setLibraryPaths(new ArrayList<>(List.of(path)));
        return library;
    }

    /** A book with metadata and one real file on disk. */
    private BookEntity book(LibraryEntity library, String title, BookFileType type, String fileName) {
        LibraryPathEntity path = library.getLibraryPaths().getFirst();
        try {
            Files.writeString(Path.of(path.getPath(), fileName), "test file");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        BookEntity book = BookEntity.builder().library(library).libraryPath(path).addedOn(Instant.now()).deleted(false).build();
        entityManager.persist(book);
        entityManager.flush();
        BookMetadataEntity metadata = BookMetadataEntity.builder().book(book).title(title).build();
        entityManager.persist(metadata);
        book.setMetadata(metadata);
        BookFileEntity file = BookFileEntity.builder()
                .book(book)
                .fileName(fileName)
                .fileSubPath("")
                .isBookFormat(true)
                .bookType(type)
                .fileSizeKb(1L)
                .currentHash("hash-" + UUID.randomUUID())
                .build();
        book.getBookFiles().add(file);
        entityManager.persist(file);
        entityManager.flush();
        return book;
    }
}
