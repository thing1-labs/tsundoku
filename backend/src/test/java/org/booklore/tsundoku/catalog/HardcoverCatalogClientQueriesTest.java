package org.booklore.tsundoku.catalog;

import org.booklore.model.dto.settings.AppSettings;
import org.booklore.model.dto.settings.MetadataProviderSettings;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/**
 * What each catalogue call asks Hardcover for and how it reads the answer; the transport and error
 * basics are in HardcoverCatalogClientTest (hl-67n.24 coverage).
 */
class HardcoverCatalogClientQueriesTest {

    private MockRestServiceServer server;
    private HardcoverCatalogClient client;
    private UserLookupAllowance allowance;
    private final MetadataProviderSettings.Hardcover hc = new MetadataProviderSettings.Hardcover();

    @BeforeEach
    void setUp() {
        hc.setEnabled(true);
        hc.setApiKey("app-key");
        MetadataProviderSettings providers = new MetadataProviderSettings();
        providers.setHardcover(hc);
        AppSettingService settings = mock(AppSettingService.class);
        when(settings.getAppSettings()).thenReturn(AppSettings.builder().metadataProviderSettings(providers).build());
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        allowance = mock(UserLookupAllowance.class);
        client = new HardcoverCatalogClient(builder.build(), JsonMapper.builder().build(), settings,
                new HardcoverLimits(Clock.systemUTC()), allowance);
    }

    private static String fixture(String name) {
        return HardcoverMapperTest.fixture(name).toString();
    }

    private static String booksPage(int from, int count) {
        return IntStream.range(from, from + count).mapToObj(i -> "{\"id\":" + i + ",\"title\":\"Book " + i + "\"}")
                .collect(Collectors.joining(",", "{\"data\":{\"books\":[", "]}}"));
    }

    // ---- search ----

    @Test
    void aBlankSearchNeverLeavesTheServer() {
        server.expect(never(), requestTo(HardcoverCatalogClient.ENDPOINT));
        assertThat(client.searchBooks("   ", 10)).isEmpty();
        assertThat(client.searchAuthors(null, 10)).isEmpty();
        server.verify();
        verifyNoInteractions(allowance);
    }

    @Test
    void searchTrimsTheQueryNamesTheKindAndCapsThePageAt25() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andExpect(jsonPath("$.variables.q").value("cradle"))
                .andExpect(jsonPath("$.variables.type").value("Series"))
                .andExpect(jsonPath("$.variables.n").value(25))
                .andRespond(withSuccess(fixture("search-series"), MediaType.APPLICATION_JSON));

        assertThat(client.searchSeries("  cradle  ", 500)).isNotEmpty();
        server.verify();
        verify(allowance).spend(); // the shared key counts against the caller's daily allowance
    }

    @Test
    void searchAuthorsAndBooksReadTheirOwnResultShapes() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andExpect(jsonPath("$.variables.type").value("Author"))
                .andRespond(withSuccess(fixture("search-authors"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andExpect(jsonPath("$.variables.type").value("Book"))
                .andExpect(jsonPath("$.variables.n").value(1))
                .andRespond(withSuccess(fixture("search-books"), MediaType.APPLICATION_JSON));

        assertThat(client.searchAuthors("will wight", 6)).allSatisfy(a -> assertThat(a.id()).startsWith("hardcover:"));
        assertThat(client.searchBooks("unsouled", 0)).isNotEmpty();
        server.verify();
    }

    // ---- author ----

    @Test
    void anAuthorsWorksArePagedAHundredAtATimeUpToThreeHundred() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(fixture("author"), MediaType.APPLICATION_JSON));
        for (int offset = 0; offset < 300; offset += 100) {
            server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                    .andExpect(jsonPath("$.variables.offset").value(offset))
                    .andExpect(jsonPath("$.variables.limit").value(100))
                    .andRespond(withSuccess(booksPage(offset + 1, 100), MediaType.APPLICATION_JSON));
        }

        assertThat(client.author(1)).hasValueSatisfying(d -> assertThat(d.works()).hasSize(300));
        server.verify();
    }

    @Test
    void aShortPageEndsTheWorksListEarly() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(fixture("author"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(fixture("author-works"), MediaType.APPLICATION_JSON));

        assertThat(client.author(1)).hasValueSatisfying(d -> {
            assertThat(d.author().name()).isNotBlank();
            assertThat(d.works()).hasSize(38);
        });
        server.verify();
    }

    @Test
    void anUnknownAuthorIsEmptyAndItsWorksAreNotAskedFor() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andRespond(withSuccess("{\"data\":{\"authors\":[]}}", MediaType.APPLICATION_JSON));
        assertThat(client.author(404)).isEmpty();
        server.verify();
    }

    @Test
    void authorProfilesAreAskedForInOneRequestOfAtMostFifty() {
        assertThat(client.authors(List.of())).isEmpty();
        assertThatThrownBy(() -> client.authors(LongStream.rangeClosed(1, 51).boxed().toList()))
                .isInstanceOf(IllegalArgumentException.class);

        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andExpect(jsonPath("$.variables.ids.length()").value(2))
                .andRespond(withSuccess(fixture("author"), MediaType.APPLICATION_JSON));
        assertThat(client.authors(List.of(1L, 2L))).hasSize(1);
        server.verify();
    }

    // ---- series, books, editions ----

    @Test
    void aSeriesHardcoverDoesNotHaveIsEmpty() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andRespond(withSuccess("{\"data\":{\"series_by_pk\":null}}", MediaType.APPLICATION_JSON));
        assertThat(client.series(404)).isEmpty();
    }

    @Test
    void booksByIdSkipTheRequestForAnEmptyList() {
        assertThat(client.books(List.of())).isEmpty();
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andExpect(jsonPath("$.variables.ids[0]").value(7))
                .andRespond(withSuccess(booksPage(7, 1), MediaType.APPLICATION_JSON));
        assertThat(client.books(List.of(7L))).singleElement().satisfies(b -> assertThat(b.id()).isEqualTo("hardcover:7"));
        server.verify();
    }

    @Test
    void editionsAreReadForOneBook() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andExpect(jsonPath("$.variables.id").value(9))
                .andRespond(withSuccess(fixture("editions"), MediaType.APPLICATION_JSON));
        assertThat(client.editions(9)).hasSize(11);
    }

    // ---- a user's own list ----

    @Test
    void wantToReadUsesTheUsersOwnKeyAndDoesNotSpendTheSharedAllowance() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer user-key"))
                .andExpect(jsonPath("$.variables.limit").value(500))
                // Hasura gives "me" as a one-element list; a row whose book is gone is skipped
                .andRespond(withSuccess("{\"data\":{\"me\":[{\"user_books\":[{\"book\":{\"id\":5,\"title\":\"A\"}},{\"book\":null}]}]}}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.wantToRead(" Bearer user-key ", 500)).extracting(Catalog.Book::id).containsExactly("hardcover:5");
        verifyNoInteractions(allowance);
    }

    @Test
    void wantToReadAlsoReadsMeAsAPlainObject() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andRespond(withSuccess("{\"data\":{\"me\":{\"user_books\":[{\"book\":{\"id\":6,\"title\":\"B\"}}]}}}",
                        MediaType.APPLICATION_JSON));
        assertThat(client.wantToRead("user-key", 10)).hasSize(1);
    }

    @Test
    void wantToReadWithoutAUserKeyIsNotConfigured() {
        assertThatThrownBy(() -> client.wantToRead("  ", 10)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.NOT_CONFIGURED));
        // only the prefix: before the fix this went out as "Authorization: Bearer Bearer"
        assertThatThrownBy(() -> client.wantToRead("Bearer ", 10)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.NOT_CONFIGURED));
    }

    @Test
    void anAppKeyOfOnlyTheBearerPrefixIsNotConfigured() {
        hc.setApiKey(" bearer ");
        assertThat(client.isConfigured()).isFalse();
    }

    @Test
    void aKeyThatMerelyStartsWithBearerIsKeptWhole() {
        hc.setApiKey("BearerlyAKey");
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer BearerlyAKey"))
                .andRespond(withSuccess(booksPage(1, 1), MediaType.APPLICATION_JSON));
        assertThat(client.books(List.of(1L))).hasSize(1);
        server.verify();
    }

    // ---- replies that are not data ----

    @Test
    void aForbiddenReplyMeansTheKeyLacksAScope() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class, e -> {
            assertThat(e.reason()).isEqualTo(Reason.KEY_REJECTED);
            assertThat(e.getMessage()).contains("permission");
        });
    }

    @Test
    void aServerErrorOrAnUnreadableBodyIsUnavailable() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withServerError());
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess("<html>oops", MediaType.TEXT_HTML));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                    e -> assertThat(e.reason()).isEqualTo(Reason.UNAVAILABLE));
        }
    }

    @Test
    void aNetworkFailureIsUnavailableNotARawException() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withException(new IOException("connection reset")));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.UNAVAILABLE));
    }

    @Test
    void aTopLevelErrorWithoutDataIsReadToo() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andRespond(withSuccess("{\"error\":\"Unauthorized\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.KEY_REJECTED));
    }

    @Test
    void aThrottleMessageInsideTheReplyIsRetriedOnceThenReported() {
        String throttled = "{\"errors\":[{\"message\":\"Throttled: rate limit exceeded\"}]}";
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(throttled, MediaType.APPLICATION_JSON));
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(throttled, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.RATE_LIMITED));
        server.verify();
    }

    @Test
    void quotaIsUnknownWhenHardcoverIsNotSetUp() {
        hc.setApiKey(null);
        assertThat(client.quota().dailyRemaining()).isNull();
        assertThat(client.quota().dailyResetAt()).isNull();
    }

    // ---- request and reply sizes, key errors (hl-67n.24 items 4-6) ----

    @Test
    void booksByIdAreAskedForAtMostFiftyAtATime() {
        assertThatThrownBy(() -> client.books(LongStream.rangeClosed(1, 51).boxed().toList()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aReplyLargerThanTheCapIsNotReadAndIsUnavailable() {
        String huge = "{\"data\":{\"pad\":\"" + "x".repeat(HardcoverCatalogClient.MAX_REPLY_BYTES) + "\"}}";
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(huge, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class, e -> {
            assertThat(e.reason()).isEqualTo(Reason.UNAVAILABLE);
            assertThat(e.getMessage()).contains("too large");
        });
    }

    @Test
    void aReplyExactlyAtTheCapIsRead() throws IOException {
        byte[] atCap = new byte[HardcoverCatalogClient.MAX_REPLY_BYTES];
        java.util.Arrays.fill(atCap, (byte) 'a');
        assertThat(HardcoverCatalogClient.readCapped(new java.io.ByteArrayInputStream(atCap))).hasSize(atCap.length);
        byte[] over = java.util.Arrays.copyOf(atCap, atCap.length + 1);
        assertThat(HardcoverCatalogClient.readCapped(new java.io.ByteArrayInputStream(over))).isNull();
    }

    @Test
    void aQueryErrorThatMerelyMentionsTokenIsNotAKeyProblem() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(
                "{\"errors\":[{\"message\":\"field 'token' not found in type: 'books'\",\"extensions\":{\"code\":\"validation-failed\"}}]}",
                MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.UNAVAILABLE));
    }

    @Test
    void hasurasInvalidJwtCodeIsAKeyProblemWhateverTheWording() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(
                "{\"errors\":[{\"message\":\"Could not verify the request\",\"extensions\":{\"code\":\"invalid-jwt\"}}]}",
                MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.KEY_REJECTED));
    }

    @Test
    void anExpiredTokenIsStillAKeyProblem() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(
                "{\"errors\":[{\"message\":\"JWTExpired\"}]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.KEY_REJECTED));
    }
}
