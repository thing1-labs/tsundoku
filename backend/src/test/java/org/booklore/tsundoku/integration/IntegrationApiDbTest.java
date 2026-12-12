package org.booklore.tsundoku.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.booklore.BookloreApplication;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.APIException;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.entity.BookLoreUserEntity;
import org.booklore.service.task.TaskCronService;
import org.booklore.test.DatabaseTest;
import org.booklore.tsundoku.integration.IntegrationDtos.*;
import org.booklore.tsundoku.wants.WantEntity;
import org.booklore.tsundoku.wants.WantEntity.Formats;
import org.booklore.tsundoku.wants.WantEntity.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The integration API's services against MariaDB with the real schema (hl-67n.44). */
@DatabaseTest
@SpringBootTest(classes = BookloreApplication.class)
@TestPropertySource(properties = {
        "app.path-config=build/tmp/test-config",
        "app.bookdrop-folder=build/tmp/test-bookdrop",
        "spring.main.allow-bean-definition-overriding=true",
        "spring.task.scheduling.enabled=false",
        "app.task.scan-library-cron=*/1 * * * * *",
        "app.task.process-bookdrop-cron=*/1 * * * * *",
        "app.features.oidc-enabled=false",
        "spring.jpa.properties.hibernate.connection.provider_disables_autocommit=false"
})
@Import(IntegrationApiDbTest.TestConfig.class)
class IntegrationApiDbTest {

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        TaskCronService taskCronService() {
            return mock(TaskCronService.class);
        }
    }

    @Autowired
    private IntegrationService integrations;
    @Autowired
    private AcquisitionService acquisition;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;
    @PersistenceContext
    private EntityManager em;
    @MockitoBean
    private AuthenticationService authenticationService;

    private long alice;
    private long bob;
    private final String run = UUID.randomUUID().toString().substring(0, 8);

    @BeforeEach
    void setUp() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            // in the transaction: outside one the pool does not commit them, and an earlier test's wants stay
            jdbc.update("DELETE FROM tsundoku_acquisition_event");
            jdbc.update("DELETE FROM tsundoku_acquisition");
            jdbc.update("DELETE FROM tsundoku_want");
            alice = user("alice", "Alice");
            bob = user("bob", "Bob");
        });
        when(authenticationService.getAuthenticatedUser()).thenReturn(BookLoreUser.builder().id(alice).username("alice").build());
    }

    @Test
    void aTokenWorksUntilItIsRevokedAndOnlyItsHashIsStored() {
        CreatedIntegration made = integrations.create("  Add-on  ");

        assertThat(made.integration().name()).isEqualTo("Add-on");
        assertThat(made.integration().tokenHint()).isEqualTo(made.token().substring(made.token().length() - 4));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_integration WHERE token_hash = ?", Integer.class,
                IntegrationTokens.hash(made.token()))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_integration WHERE token_hash LIKE ?", Integer.class,
                "%" + made.token().substring(4, 20) + "%")).isZero();

        assertThat(integrations.authenticate(made.token())).get().extracting(IntegrationPrincipal::name).isEqualTo("Add-on");
        assertThat(integrations.list()).anySatisfy(v -> assertThat(v.lastUsedAt()).isNotNull());

        integrations.revoke(made.integration().id());
        assertThat(integrations.authenticate(made.token())).isEmpty();
        assertThat(integrations.authenticate(IntegrationTokens.newToken())).isEmpty();
    }

    @Test
    void aGalleryTokenIsManagedOnItsRowNotUnderManualTokens() { // hl-67n.117
        CreatedIntegration manual = integrations.create("Manual " + run);
        CreatedIntegration gallery = integrations.create("Gallery " + run);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> jdbc.update("""
                INSERT INTO tsundoku_installed_integration (manifest_id, name, version, kind, official, manifest_json,
                    manifest_sha256, settings_json, enabled, integration_id, installed_at, updated_at)
                VALUES (?, ?, '1.0.0', 'service', TRUE, '{}', REPEAT('0', 64), '{}', TRUE, ?, NOW(6), NOW(6))""",
                "test-" + run, "Gallery " + run, gallery.integration().id()));
        try {
            assertThat(integrations.list()).extracting(IntegrationView::id)
                    .contains(manual.integration().id()).doesNotContain(gallery.integration().id());

            assertThatThrownBy(() -> integrations.revokeManual(gallery.integration().id()))
                    .hasMessageContaining("Gallery " + run).hasMessageContaining("Integrations gallery");
            assertThat(integrations.authenticate(gallery.token())).isPresent();

            integrations.revokeManual(manual.integration().id());
            assertThat(integrations.authenticate(manual.token())).isEmpty();
        } finally {
            new TransactionTemplate(transactionManager).executeWithoutResult(tx ->
                    jdbc.update("DELETE FROM tsundoku_installed_integration WHERE manifest_id = ?", "test-" + run));
        }
    }

    @Test
    void theQueueHasOneEntryPerApprovedBookWithEveryRequester() {
        want(alice, "hardcover:" + run + "1", "Dune", Formats.EBOOK, Status.QUEUED, Instant.parse("2026-11-01T00:00:00Z"));
        want(bob, "hardcover:" + run + "1", "Dune", Formats.AUDIOBOOK, Status.QUEUED, Instant.parse("2026-11-02T00:00:00Z"));
        want(bob, "hardcover:" + run + "2", "Waiting for an answer", Formats.ANY, Status.WANTED, null);
        want(alice, "hardcover:" + run + "3", "Only on a list", Formats.ANY, Status.LISTED, null);
        want(bob, "hardcover:" + run + "4", "Declined", Formats.ANY, Status.DECLINED, null);

        List<QueuedBook> queue = acquisition.feed().books();

        assertThat(queue).singleElement().satisfies(b -> {
            assertThat(b.id()).isEqualTo("hardcover:" + run + "1");
            assertThat(b.catalog()).isEqualTo("hardcover");
            assertThat(b.catalogBookId()).isEqualTo(run + "1");
            assertThat(b.authors()).containsExactly("Frank Herbert");
            assertThat(b.series()).isEqualTo(new Series("Dune", 1f));
            assertThat(b.needs()).containsExactly("EBOOK", "AUDIOBOOK");
            assertThat(b.requestedBy()).extracting(Requester::name).containsExactlyInAnyOrder("Alice", "Bob");
            assertThat(b.queuedAt()).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));
            assertThat(b.status()).isNull();
            assertThat(b.language()).isEqualTo("en"); // nobody chose one
        });
    }

    @Test
    void theQueueAsksForTheFirstRequestersLanguage() { // hl-67n.107
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            jdbc.update("INSERT INTO user_settings (user_id, setting_key, setting_value, created_at, updated_at) "
                    + "VALUES (?, 'tsundokuLanguage', 'de-DE', NOW(6), NOW(6))", bob);
            jdbc.update("INSERT INTO user_settings (user_id, setting_key, setting_value, created_at, updated_at) "
                    + "VALUES (?, 'tsundokuLanguage', 'fr', NOW(6), NOW(6))", alice);
        });
        want(bob, "hardcover:" + run + "6", "Der Wüstenplanet", Formats.EBOOK, Status.QUEUED, Instant.now());
        want(alice, "hardcover:" + run + "6", "Der Wüstenplanet", Formats.EBOOK, Status.QUEUED, Instant.now());

        assertThat(acquisition.feed().books()).singleElement().extracting(QueuedBook::language).isEqualTo("de");
    }

    @Test
    void reportsBecomeTheStatusAndChangesBecomeHistory() {
        String id = "hardcover:" + run + "5";
        want(alice, id, "Dune", Formats.EBOOK, Status.QUEUED, Instant.now());
        IntegrationPrincipal tool = principal("Add-on");

        acquisition.report(tool, id, new Report(AcquisitionState.SEARCHING, null, null, null, null, null));
        acquisition.report(tool, id, new Report(AcquisitionState.DOWNLOADING, 10, null, "Dune.epub", null, null));
        acquisition.report(tool, id, new Report(AcquisitionState.DOWNLOADING, 60, null, "Dune.epub", null, null));
        BookStatus last = acquisition.report(tool, id, new Report(AcquisitionState.FAILED, 99, "  checksum mismatch ", "Dune.epub", null, null));

        assertThat(last.state()).isEqualTo("FAILED");
        assertThat(last.progress()).as("progress belongs to DOWNLOADING only").isNull();
        assertThat(last.message()).isEqualTo("checksum mismatch");
        assertThat(last.integration()).isEqualTo("Add-on");
        assertThat(acquisition.book(id).status().state()).isEqualTo("FAILED");
        // progress 10 -> 60 updated the status without a new history line
        assertThat(acquisition.history(id)).extracting(Event::state).containsExactly("SEARCHING", "DOWNLOADING", "FAILED");
        assertThat(acquisition.statuses(List.of(id, "hardcover:none"))).containsOnlyKeys(id);
    }

    @Test
    void aRetryClearsAFailedStatusAndKeepsTheHistory() {
        String id = "hardcover:" + run + "7";
        want(alice, id, "Dune", Formats.EBOOK, Status.QUEUED, Instant.now());
        IntegrationPrincipal tool = principal("Add-on");
        acquisition.report(tool, id, new Report(AcquisitionState.DOWNLOADING, 10, null, "Dune.epub", null, null));
        assertThatThrownBy(() -> acquisition.retry(id)).as("only a failed download").isInstanceOf(APIException.class);

        acquisition.report(tool, id, new Report(AcquisitionState.FAILED, null, "no release", null, null, null));
        acquisition.retry(id);

        assertThat(acquisition.book(id).status()).isNull();
        assertThat(acquisition.history(id)).extracting(Event::state).containsExactly("DOWNLOADING", "FAILED");
        assertThatThrownBy(() -> acquisition.retry(id)).isInstanceOf(APIException.class);
    }

    @Test
    void eachFormatHasItsOwnStatus() {
        String id = "hardcover:" + run + "8";
        want(alice, id, "Dune", Formats.BOTH, Status.QUEUED, Instant.now());
        IntegrationPrincipal tool = principal("Add-on");
        acquisition.report(tool, id, new Report(AcquisitionState.SEARCHING, null, null, null, null, null));
        acquisition.report(tool, id, new Report(AcquisitionState.FAILED, null, "no audiobook", null, null, AcquisitionFormat.AUDIOBOOK));
        acquisition.report(tool, id, new Report(AcquisitionState.IMPORTED, null, null, null, null, AcquisitionFormat.EBOOK));

        // the report that named no format is gone, and the ebook's success does not hide the audiobook's failure
        assertThat(acquisition.book(id).statuses()).extracting(BookStatus::format, BookStatus::state)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("EBOOK", "IMPORTED"),
                        org.assertj.core.groups.Tuple.tuple("AUDIOBOOK", "FAILED"));
        assertThat(acquisition.book(id).status().format()).as("the newest").isEqualTo("EBOOK");
        assertThat(acquisition.history(id)).extracting(Event::format).containsExactly(null, "AUDIOBOOK", "EBOOK");

        acquisition.retry(id);
        assertThat(acquisition.book(id).statuses()).extracting(BookStatus::format).containsExactly("EBOOK");
    }

    @Test
    void anImportReportMovesTheWantToTheHistoryEvenWithoutATitleMatch() {
        // hl-67n.13.2: Sunreach came inside "Skyward Flight - The Collection"; a collection counts (Jarod, 12-10)
        String id = "hardcover:" + run + "9";
        String both = "hardcover:" + run + "10";
        want(alice, id, "Sunreach", Formats.EBOOK, Status.QUEUED, Instant.now());
        want(alice, both, "Evershore", Formats.BOTH, Status.QUEUED, Instant.now());
        IntegrationPrincipal tool = principal("Add-on");
        acquisition.report(tool, id, new Report(AcquisitionState.IMPORTED, null, null, null, null, AcquisitionFormat.EBOOK));
        acquisition.report(tool, both, new Report(AcquisitionState.IMPORTED, null, null, null, null, AcquisitionFormat.EBOOK));

        assertThat(jdbc.queryForObject("SELECT status FROM tsundoku_want WHERE catalog_id = ?", String.class, id))
                .isEqualTo("ARRIVED");
        assertThat(jdbc.queryForObject("SELECT arrived_at IS NOT NULL FROM tsundoku_want WHERE catalog_id = ?", Boolean.class, id))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM tsundoku_want WHERE catalog_id = ?", String.class, both))
                .as("the audiobook is still to come").isEqualTo("QUEUED");
    }

    @Test
    void aBookThatIsNoLongerQueuedCannotBeReportedOn() {
        String id = "hardcover:" + run + "6";
        want(alice, id, "Dune", Formats.EBOOK, Status.WANTED, null);

        assertThatThrownBy(() -> acquisition.report(principal("Add-on"), id, new Report(AcquisitionState.SEARCHING, null, null, null, null, null)))
                .isInstanceOf(APIException.class);
        assertThatThrownBy(() -> acquisition.book(id)).isInstanceOf(APIException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_acquisition WHERE catalog_id = ?", Integer.class, id)).isZero();
    }

    // ---- helpers -------------------------------------------------------------------------------

    private IntegrationPrincipal principal(String name) {
        CreatedIntegration made = integrations.create(name);
        return integrations.authenticate(made.token()).orElseThrow();
    }

    private long user(String username, String name) {
        BookLoreUserEntity u = BookLoreUserEntity.builder()
                .username("security-free-" + username + "-" + run)
                .passwordHash("not-a-real-hash")
                .isDefaultPassword(false)
                .name(name)
                .build();
        em.persist(u);
        return u.getId();
    }

    private void want(long userId, String catalogId, String title, Formats formats, Status status, Instant decidedAt) {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> em.persist(WantEntity.builder()
                .userId(userId).catalogId(catalogId).title(title).authors("Frank Herbert")
                .seriesName("Dune").seriesPosition(1f).formats(formats).status(status)
                .decidedAt(decidedAt).decidedBy(decidedAt == null ? null : alice).build()));
    }
}
