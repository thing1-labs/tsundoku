package org.booklore.tsundoku.security;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.Filter;
import org.booklore.BookloreApplication;
import org.booklore.test.DatabaseTest;
import org.booklore.config.security.JwtUtils;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookLoreUserEntity;
import org.booklore.model.entity.LibraryEntity;
import org.booklore.model.entity.LibraryPathEntity;
import org.booklore.model.entity.UserPermissionsEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.service.task.TaskCronService;
import org.booklore.tsundoku.authors.AuthorInfoFetcher;
import org.booklore.tsundoku.discovery.CatalogLinkService;
import org.booklore.tsundoku.discovery.DiscoveryService;
import org.booklore.tsundoku.editions.EditionMergeService;
import org.booklore.tsundoku.editions.EditionSuggestionService;
import org.booklore.tsundoku.matching.BookMatchService;
import org.booklore.tsundoku.integration.AcquisitionService;
import org.booklore.tsundoku.integration.IntegrationPrincipal;
import org.booklore.tsundoku.integration.IntegrationService;
import org.booklore.tsundoku.wants.RequestSettings;
import org.booklore.tsundoku.wants.WantService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Who may call each Tsundoku endpoint. Requests go through the real security filter chain, the real
 * role checks and the real library access checks; only the services behind the endpoints are mocks.
 *
 * <p>Every fork endpoint must be listed in {@link #endpoints()}: {@link #everyForkEndpointIsListed()}
 * fails when one is added without deciding who may call it.
 */
// Tsundoku: upstream dropped H2 (#3228); this runs on MariaDB with the real Flyway schema, as a database test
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
@Import(TsundokuEndpointSecurityTest.TestConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TsundokuEndpointSecurityTest {

    private static final String API = "/api/v1/tsundoku";

    /** The callers. Everyone but ANONYMOUS and the two outsiders is assigned to library A. */
    enum Who {ANONYMOUS, READER, EDITOR, LIBRARIAN, ADMIN, OUTSIDE_EDITOR, OUTSIDE_LIBRARIAN}

    /** The least an endpoint asks for. An admin passes all of them. */
    enum Needs {LOGIN, EDIT_METADATA, MANAGE_LIBRARY, /** BookDrop access; none of the test users but the admin has it */ BOOKDROP,
        /** the upload right; none of the test users but the admin has it */ UPLOAD, ADMIN, /** an integration token; no user gets in, admins included */ INTEGRATION}

    /** {@code pattern} is the mapping as declared, {@code url} a request that matches it. */
    record Endpoint(HttpMethod method, String pattern, String url, String body, Needs needs) {
        Endpoint withPattern(String declared) {
            return new Endpoint(method, declared, url, body, needs);
        }

        @Override
        public String toString() {
            return method + " " + pattern;
        }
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
    private WebApplicationContext context;
    @Autowired
    private JwtUtils jwtUtils;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    @MockitoBean
    private DiscoveryService discovery;
    @MockitoBean
    private CatalogLinkService links;
    @MockitoBean
    private org.booklore.tsundoku.discovery.NotASeriesService notASeries;
    @MockitoBean
    private WantService wants;
    @MockitoBean
    private org.booklore.tsundoku.matching.MatchReviewService matchReview;
    @MockitoBean
    private EditionSuggestionService suggestions;
    @MockitoBean
    private EditionMergeService merges;
    @MockitoBean
    private AuthorInfoFetcher authorInfo;
    @MockitoBean
    private org.booklore.tsundoku.authors.AuthorDuplicateService authorDuplicates;
    @MockitoBean
    private org.booklore.tsundoku.bookdrop.ImportDestinationService importDestinations;
    @MockitoBean
    private BookMatchService matches;
    @MockitoBean
    private AcquisitionService acquisition;
    @MockitoBean
    private IntegrationService integrations;
    @MockitoBean
    private org.booklore.tsundoku.publicdomain.PublicDomainService publicDomain;
    @MockitoBean
    private org.booklore.tsundoku.gallery.GalleryService gallery;
    @MockitoBean
    private org.booklore.tsundoku.version.UpdateCheck updateCheck;
    @MockitoBean
    private org.booklore.tsundoku.integration.DeliveryService deliveries;
    @MockitoBean
    private RequestSettings requestSettings;

    private MockMvc mvc;
    private final Map<Who, String> tokens = new EnumMap<>(Who.class);
    private long libraryA;
    private long libraryB;
    private long ebookA;
    private long audiobookA;
    private long bookB;

    @BeforeAll
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class))
                .build();
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            LibraryEntity a = library("Security test A");
            LibraryEntity b = library("Security test B");
            libraryA = a.getId();
            libraryB = b.getId();
            ebookA = book(a);
            audiobookA = book(a);
            bookB = book(b);
            tokens.put(Who.READER, user("reader", a, UserPermissionsEntity.builder()));
            tokens.put(Who.EDITOR, user("editor", a, UserPermissionsEntity.builder().permissionEditMetadata(true)));
            tokens.put(Who.LIBRARIAN, user("librarian", a, UserPermissionsEntity.builder().permissionManageLibrary(true)));
            tokens.put(Who.ADMIN, user("admin", null, UserPermissionsEntity.builder().permissionAdmin(true)));
            tokens.put(Who.OUTSIDE_EDITOR, user("outside-editor", b, UserPermissionsEntity.builder().permissionEditMetadata(true)));
            tokens.put(Who.OUTSIDE_LIBRARIAN, user("outside-librarian", b, UserPermissionsEntity.builder().permissionManageLibrary(true)));
        });
    }

    // ---- the table -------------------------------------------------------------------------------

    List<Endpoint> endpoints() {
        String link = "{\"catalogId\":\"hardcover:1\",\"catalogName\":\"Name\"}";
        String want = "{\"catalogId\":\"hardcover:1\",\"formats\":\"ANY\"}";
        String pair = "{\"ebookBookId\":" + ebookA + ",\"audiobookBookId\":" + audiobookA + "}";
        return List.of(
                // hl-67n.105.4: public domain ebooks, for every signed-in user (the service checks library access)
                get("/public-domain/available", "/public-domain/available", Needs.LOGIN),
                get("/public-domain/titles", "/public-domain/titles?q=austen", Needs.LOGIN),
                post("/public-domain/titles/gutenberg/1342/add", null, Needs.UPLOAD).withPattern(API + "/public-domain/titles/{source}/{id}/add"),
                get("/public-domain/downloads", "/public-domain/downloads", Needs.LOGIN),
                get("/discover/status", "/discover/status", Needs.LOGIN),
                get("/discover/search", "/discover/search?q=dune", Needs.LOGIN),
                get("/discover/authors/{catalogId}", "/discover/authors/hardcover:1", Needs.LOGIN),
                get("/discover/library-authors/{authorId}", "/discover/library-authors/1", Needs.LOGIN),
                get("/discover/library-authors/{authorId}/candidates", "/discover/library-authors/1/candidates", Needs.MANAGE_LIBRARY),
                put("/discover/library-authors/{authorId}/link", "/discover/library-authors/1/link", link, Needs.MANAGE_LIBRARY),
                get("/discover/series/{catalogId}", "/discover/series/hardcover:1", Needs.LOGIN),
                get("/discover/library-series", "/discover/library-series?name=Dune", Needs.LOGIN),
                get("/discover/library-series/candidates", "/discover/library-series/candidates?name=Dune", Needs.MANAGE_LIBRARY),
                put("/discover/library-series/link", "/discover/library-series/link?name=Dune", link, Needs.MANAGE_LIBRARY),
                put("/discover/library-series/not-a-series", "/discover/library-series/not-a-series?name=Dune", null, Needs.EDIT_METADATA),
                get("/discover/books/{catalogId}", "/discover/books/hardcover:1", Needs.LOGIN),

                get("/editions/suggestions", "/editions/suggestions?libraryId=" + libraryA, Needs.MANAGE_LIBRARY),
                post("/editions/combine", pair, Needs.MANAGE_LIBRARY),
                post("/editions/dismiss", pair, Needs.MANAGE_LIBRARY),

                get("/authors/fetch-missing", "/authors/fetch-missing", Needs.EDIT_METADATA),
                post("/authors/fetch-missing", null, Needs.EDIT_METADATA),
                get("/authors/duplicates", "/authors/duplicates", Needs.ADMIN),
                post("/authors/duplicates/merge", "{\"keepId\":1,\"mergeIds\":[2]}", Needs.ADMIN),
                post("/authors/duplicates/dismiss", "{\"authorIds\":[1,2]}", Needs.ADMIN),
                get("/bookdrop/destinations", "/bookdrop/destinations", Needs.BOOKDROP),
                get("/libraries/settings", "/libraries/settings", Needs.LOGIN),
                put("/libraries/main", "/libraries/main", "{\"libraryId\":1}", Needs.ADMIN),
                put("/libraries/mine", "/libraries/mine", "{\"libraryId\":null}", Needs.LOGIN),

                get("/wants", "/wants", Needs.LOGIN),
                post("/wants", want, Needs.LOGIN),
                new Endpoint(HttpMethod.DELETE, API + "/wants/{wantId}", API + "/wants/1", null, Needs.LOGIN),
                new Endpoint(HttpMethod.GET, API + "/report/context", API + "/report/context", null, Needs.LOGIN),
                new Endpoint(HttpMethod.POST, API + "/series-sizes", API + "/series-sizes", "{\"names\":[\"Harry Potter\"]}", Needs.LOGIN),
                post("/wants/series", "{\"seriesId\":\"hardcover:1\",\"catalogIds\":[\"hardcover:1\"],\"formats\":\"ANY\"}", Needs.LOGIN),
                post("/wants/import/hardcover", null, Needs.LOGIN),
                get("/wants/requests", "/wants/requests", Needs.ADMIN),
                post("/wants/get", want, Needs.ADMIN),
                post("/wants/approve", "{\"catalogIds\":[\"hardcover:1\"]}", Needs.ADMIN),
                post("/wants/decline", "{\"catalogId\":\"hardcover:1\",\"note\":\"no\"}", Needs.ADMIN),

                put("/books/{bookId}/match", "/books/" + ebookA + "/match", "{\"catalogId\":\"hardcover:1\"}", Needs.EDIT_METADATA),

                get("/series-in-titles", "/series-in-titles?libraryId=" + libraryA, Needs.MANAGE_LIBRARY),
                new Endpoint(HttpMethod.POST, API + "/series-in-titles", API + "/series-in-titles?libraryId=" + libraryA, null, Needs.MANAGE_LIBRARY),
                get("/match-review", "/match-review", Needs.ADMIN),
                post("/match-review/check-suspects", null, Needs.ADMIN),
                get("/own-isbns", "/own-isbns?libraryId=" + libraryA, Needs.MANAGE_LIBRARY),
                new Endpoint(HttpMethod.POST, API + "/own-isbns", API + "/own-isbns?libraryId=" + libraryA, null, Needs.MANAGE_LIBRARY),

                get("/integrations", "/integrations", Needs.ADMIN),
                post("/integrations", "{\"name\":\"Add-on\"}", Needs.ADMIN),
                new Endpoint(HttpMethod.DELETE, API + "/integrations/{id}", API + "/integrations/1", null, Needs.ADMIN),
                get("/integrations/acquisitions", "/integrations/acquisitions", Needs.ADMIN),
                get("/integrations/deliveries", "/integrations/deliveries", Needs.ADMIN),
                get("/wants/settings", "/wants/settings", Needs.ADMIN),
                put("/wants/settings", "/wants/settings",
                        "{\"approveLateJoiners\":true,\"ebookCopy\":\"COPY\",\"audiobookCopy\":\"HARDLINK\"}", Needs.ADMIN),
                get("/integrations/acquisitions/{catalogId}/history", "/integrations/acquisitions/hardcover:1/history", Needs.ADMIN),
                new Endpoint(HttpMethod.POST, API + "/integrations/acquisitions/{catalogId}/retry",
                        API + "/integrations/acquisitions/hardcover:1/retry", null, Needs.ADMIN),

                // hl-67n.105: the integrations gallery, admins only
                get("/gallery", "/gallery", Needs.ADMIN),
                post("/gallery/refresh", null, Needs.ADMIN),
                put("/gallery/allow-unofficial", "/gallery/allow-unofficial", "{\"allow\":true}", Needs.ADMIN),

                // hl-67n.119: the update check switch, admins only
                get("/update-check", "/update-check", Needs.ADMIN),
                put("/update-check", "/update-check", "{\"enabled\":false}", Needs.ADMIN),
                get("/gallery/available/{manifestId}", "/gallery/available/tsumu", Needs.ADMIN),
                post("/gallery/available/tsumu/add", null, Needs.ADMIN).withPattern(API + "/gallery/available/{manifestId}/add"),
                post("/gallery/file/preview", "{}", Needs.ADMIN),
                post("/gallery/file/add", "{}", Needs.ADMIN),
                get("/gallery/installed/{id}", "/gallery/installed/1", Needs.ADMIN),
                put("/gallery/installed/{id}/settings", "/gallery/installed/1/settings", "{}", Needs.ADMIN),
                put("/gallery/installed/{id}/enabled", "/gallery/installed/1/enabled", "{\"enabled\":false}", Needs.ADMIN),
                post("/gallery/installed/1/update", null, Needs.ADMIN).withPattern(API + "/gallery/installed/{id}/update"),
                post("/gallery/installed/1/token", null, Needs.ADMIN).withPattern(API + "/gallery/installed/{id}/token"),
                new Endpoint(HttpMethod.DELETE, API + "/gallery/installed/{id}", API + "/gallery/installed/1", null, Needs.ADMIN),
                get("/integration/settings", "/integration/settings", Needs.INTEGRATION),
                get("/integration/ping", "/integration/ping", Needs.INTEGRATION),
                get("/integration/queue", "/integration/queue", Needs.INTEGRATION),
                get("/integration/queue/{id}", "/integration/queue/hardcover:1", Needs.INTEGRATION),
                post("/integration/queue/hardcover:1/status", "{\"state\":\"SEARCHING\"}", Needs.INTEGRATION)
                        .withPattern(API + "/integration/queue/{id}/status"),
                get("/integration/queue/{id}/history", "/integration/queue/hardcover:1/history", Needs.INTEGRATION)
        );
    }

    Stream<Arguments> endpointsAndCallers() {
        List<Who> insiders = List.of(Who.ANONYMOUS, Who.READER, Who.EDITOR, Who.LIBRARIAN, Who.ADMIN);
        return endpoints().stream().flatMap(e -> insiders.stream().map(who -> Arguments.of(e, who)));
    }

    // ---- tests -----------------------------------------------------------------------------------

    @ParameterizedTest(name = "{0} as {1}")
    @MethodSource("endpointsAndCallers")
    void eachEndpointLetsInOnlyTheRolesItShould(Endpoint endpoint, Who who) throws Exception {
        int status = call(endpoint.method(), endpoint.url(), endpoint.body(), who);

        if (who == Who.ANONYMOUS || endpoint.needs() == Needs.INTEGRATION) {
            // a user's login never opens the integration API: its chain only reads integration tokens
            assertThat(status).as("without a login, or a user on the integration API").isEqualTo(401);
        } else if (allowed(who, endpoint.needs())) {
            assertThat(status).as("allowed").isBetween(200, 299);
        } else {
            assertThat(status).as("refused").isEqualTo(403);
        }
    }

    @Test
    void everyForkEndpointIsListed() {
        Set<String> declared = new TreeSet<>();
        context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class).getHandlerMethods()
                .forEach((info, handler) -> {
                    if (handler.getBeanType().getName().startsWith("org.booklore.tsundoku.")) {
                        info.getMethodsCondition().getMethods().forEach(method ->
                                info.getPatternValues().forEach(pattern -> declared.add(method + " " + pattern)));
                    }
                });
        Set<String> listed = new TreeSet<>();
        endpoints().forEach(e -> listed.add(e.toString()));

        assertThat(declared).isNotEmpty();
        assertThat(listed).as("every Tsundoku endpoint needs a row in endpoints()").isEqualTo(declared);
    }

    @Test
    void everyForkEndpointLivesUnderTheTsundokuPrefix() {
        assertThat(endpoints()).allSatisfy(e -> assertThat(e.pattern()).startsWith(API + "/"));
    }

    @Test
    void anIntegrationTokenOpensTheIntegrationApiAndNothingElse() throws Exception {
        String token = "tsk_" + "a".repeat(43);
        when(integrations.authenticate(token)).thenReturn(Optional.of(new IntegrationPrincipal(7, "Add-on")));

        for (Endpoint e : endpoints()) {
            int status = callWithIntegrationToken(e.method(), e.url(), e.body(), token);
            if (e.needs() == Needs.INTEGRATION) {
                assertThat(status).as("%s with the token", e).isBetween(200, 299);
            } else {
                assertThat(status).as("%s with the token", e).isEqualTo(401);
            }
        }
    }

    @Test
    void anUnknownIntegrationTokenIsRefused() throws Exception {
        when(integrations.authenticate(anyString())).thenReturn(Optional.empty());
        assertThat(callWithIntegrationToken(HttpMethod.GET, API + "/integration/queue", null, "tsk_" + "b".repeat(43))).isEqualTo(401);
        verifyNoInteractions(acquisition);
    }

    @Test
    void aBadTokenIsTreatedAsNoLogin() throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.get(API + "/wants")
                .header("Authorization", "Bearer not-a-token");
        assertThat(mvc.perform(request).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void editionSuggestionsAreRefusedForALibraryTheCallerIsNotAssignedTo() throws Exception {
        assertThat(call(HttpMethod.GET, API + "/editions/suggestions?libraryId=" + libraryA, null, Who.OUTSIDE_LIBRARIAN)).isEqualTo(403);
        assertThat(call(HttpMethod.GET, API + "/editions/suggestions?libraryId=" + libraryB, null, Who.LIBRARIAN)).isEqualTo(403);
        verifyNoInteractions(suggestions);

        assertThat(call(HttpMethod.GET, API + "/editions/suggestions?libraryId=" + libraryB, null, Who.OUTSIDE_LIBRARIAN)).isEqualTo(200);
        assertThat(call(HttpMethod.GET, API + "/editions/suggestions?libraryId=" + libraryB, null, Who.ADMIN)).isEqualTo(200);
    }

    @Test
    void combineAndDismissAreRefusedWhenEitherBookIsOutsideTheCallersLibraries() throws Exception {
        String bothInA = pair(ebookA, audiobookA);
        String secondInB = pair(ebookA, bookB);
        String firstInB = pair(bookB, audiobookA);

        for (String path : List.of("/editions/combine", "/editions/dismiss")) {
            assertThat(call(HttpMethod.POST, API + path, bothInA, Who.OUTSIDE_LIBRARIAN)).as(path).isEqualTo(403);
            assertThat(call(HttpMethod.POST, API + path, secondInB, Who.LIBRARIAN)).as(path).isEqualTo(403);
            assertThat(call(HttpMethod.POST, API + path, firstInB, Who.LIBRARIAN)).as(path).isEqualTo(403);
        }
        verifyNoInteractions(merges, suggestions);

        assertThat(call(HttpMethod.POST, API + "/editions/combine", secondInB, Who.ADMIN)).isBetween(200, 299);
    }

    @Test
    void combineWithABookThatDoesNotExistIsNotFound() throws Exception {
        assertThat(call(HttpMethod.POST, API + "/editions/combine", pair(ebookA, 999_999L), Who.LIBRARIAN)).isEqualTo(404);
        verifyNoInteractions(merges);
    }

    @Test
    void fixMatchIsRefusedForABookOutsideTheCallersLibraries() throws Exception {
        String body = "{\"catalogId\":\"hardcover:1\"}";
        assertThat(call(HttpMethod.PUT, API + "/books/" + ebookA + "/match", body, Who.OUTSIDE_EDITOR)).isEqualTo(403);
        assertThat(call(HttpMethod.PUT, API + "/books/" + bookB + "/match", body, Who.EDITOR)).isEqualTo(403);
        verifyNoInteractions(matches);

        assertThat(call(HttpMethod.PUT, API + "/books/" + bookB + "/match", body, Who.OUTSIDE_EDITOR)).isEqualTo(200);
    }

    @Test
    void requestsWithMissingOrOversizedFieldsAreRejected() throws Exception {
        String longId = "x".repeat(65);
        assertThat(call(HttpMethod.POST, API + "/wants", "{\"catalogId\":\"\"}", Who.READER)).isEqualTo(400);
        assertThat(call(HttpMethod.POST, API + "/wants", "{\"catalogId\":\"" + longId + "\"}", Who.READER)).isEqualTo(400);
        assertThat(call(HttpMethod.POST, API + "/wants/decline", "{\"catalogId\":\"hardcover:1\",\"note\":\"" + "n".repeat(501) + "\"}", Who.ADMIN)).isEqualTo(400);
        assertThat(call(HttpMethod.POST, API + "/editions/combine", "{\"ebookBookId\":" + ebookA + "}", Who.ADMIN)).isEqualTo(400);
        assertThat(call(HttpMethod.PUT, API + "/books/" + ebookA + "/match", "{\"catalogId\":\" \"}", Who.ADMIN)).isEqualTo(400);
        assertThat(call(HttpMethod.PUT, API + "/discover/library-authors/1/link", "{\"catalogId\":\"" + longId + "\"}", Who.ADMIN)).isEqualTo(400);
        verifyNoInteractions(wants, merges, matches, links);
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static boolean allowed(Who who, Needs needs) {
        if (who == Who.ADMIN && needs != Needs.INTEGRATION) {
            return true;
        }
        return switch (needs) {
            case LOGIN -> true;
            case EDIT_METADATA -> who == Who.EDITOR;
            case MANAGE_LIBRARY -> who == Who.LIBRARIAN;
            case BOOKDROP, UPLOAD, ADMIN, INTEGRATION -> false;
        };
    }

    private int call(HttpMethod method, String url, String body, Who who) throws Exception {
        // the URL template form would treat "{...}" in a query as a variable; these URLs are literal
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, java.net.URI.create(url));
        if (who != Who.ANONYMOUS) {
            request.header("Authorization", "Bearer " + tokens.get(who));
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private int callWithIntegrationToken(HttpMethod method, String url, String body, String token) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, java.net.URI.create(url))
                .header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private static String pair(long ebook, long audiobook) {
        return "{\"ebookBookId\":" + ebook + ",\"audiobookBookId\":" + audiobook + "}";
    }

    private static Endpoint get(String pattern, String url, Needs needs) {
        return new Endpoint(HttpMethod.GET, API + pattern, API + url, null, needs);
    }

    private static Endpoint post(String path, String body, Needs needs) {
        return new Endpoint(HttpMethod.POST, API + path, API + path, body, needs);
    }

    private static Endpoint put(String pattern, String url, String body, Needs needs) {
        return new Endpoint(HttpMethod.PUT, API + pattern, API + url, body, needs);
    }

    private LibraryEntity library(String name) {
        LibraryEntity library = LibraryEntity.builder()
                .name(name)
                .icon("book")
                .watch(false)
                .formatPriority(new ArrayList<>(List.of(BookFileType.EPUB)))
                .build();
        entityManager.persist(library);
        LibraryPathEntity path = LibraryPathEntity.builder().library(library).path("/security-test/" + name).build();
        entityManager.persist(path);
        library.setLibraryPaths(new ArrayList<>(List.of(path)));
        return library;
    }

    private long book(LibraryEntity library) {
        BookEntity book = BookEntity.builder()
                .library(library)
                .libraryPath(library.getLibraryPaths().getFirst())
                .addedOn(Instant.now())
                .deleted(false)
                .build();
        entityManager.persist(book);
        entityManager.flush();
        return book.getId();
    }

    /** Creates the user and returns an access token for them. */
    private String user(String username, LibraryEntity library, UserPermissionsEntity.UserPermissionsEntityBuilder permissions) {
        BookLoreUserEntity user = BookLoreUserEntity.builder()
                .username("security-" + username)
                .passwordHash("not-a-real-hash")
                .isDefaultPassword(false)
                .name(username)
                .build();
        if (library != null) {
            user.getLibraries().add(library);
        }
        entityManager.persist(user);
        UserPermissionsEntity granted = permissions.user(user).build();
        entityManager.persist(granted);
        user.setPermissions(granted);
        entityManager.flush();
        return jwtUtils.generateAccessToken(user);
    }
}
