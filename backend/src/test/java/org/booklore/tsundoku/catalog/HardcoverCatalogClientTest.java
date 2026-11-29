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

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HardcoverCatalogClientTest {

    private MockRestServiceServer server;
    private HardcoverCatalogClient client;
    private final MetadataProviderSettings.Hardcover hc = new MetadataProviderSettings.Hardcover();

    @BeforeEach
    void setUp() {
        hc.setEnabled(true);
        hc.setApiKey("Bearer test-key");
        MetadataProviderSettings providers = new MetadataProviderSettings();
        providers.setHardcover(hc);
        AppSettingService settings = mock(AppSettingService.class);
        when(settings.getAppSettings()).thenReturn(AppSettings.builder().metadataProviderSettings(providers).build());
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HardcoverCatalogClient(builder.build(), JsonMapper.builder().build(), settings, Clock.systemUTC());
    }

    private static String fixture(String name) {
        return HardcoverMapperTest.fixture(name).toString();
    }

    @Test
    void sendsTheKeyOnceAndReadsTheQuota() {
        HttpHeaders h = new HttpHeaders();
        h.add("RateLimit", "\"Free\";r=9;t=0, \"daily\";r=4321;t=600");
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-key"))
                .andRespond(withSuccess(fixture("series"), MediaType.APPLICATION_JSON).headers(h));
        assertThat(client.series(4968)).hasValueSatisfying(s -> assertThat(s.series().name()).isEqualTo("Cradle"));
        assertThat(client.quota().dailyRemaining()).isEqualTo(4321);
        server.verify();
    }

    @Test
    void notConfiguredWhenSwitchedOffOrKeyMissing() {
        hc.setEnabled(false);
        assertThat(client.isConfigured()).isFalse();
        assertThatThrownBy(() -> client.searchBooks("x", 5)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.NOT_CONFIGURED));
        hc.setEnabled(true);
        hc.setApiKey("  ");
        assertThat(client.isConfigured()).isFalse();
    }

    @Test
    void reportsARejectedKey() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.KEY_REJECTED));
    }

    @Test
    void reportsATokenErrorInsideAGraphqlReply() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andRespond(withSuccess("{\"errors\":[{\"message\":\"Unable to verify token\"}]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.KEY_REJECTED));
    }

    @Test
    void reportsAnExhaustedDailyQuotaWithItsResetTime() {
        HttpHeaders h = new HttpHeaders();
        h.add("RateLimit", "\"daily\";r=0;t=3600");
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(h));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class, e -> {
            assertThat(e.reason()).isEqualTo(Reason.QUOTA_EXHAUSTED);
            assertThat(e.retryAfter()).isNotNull();
        });
        // No further request goes out until the reset.
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.QUOTA_EXHAUSTED));
        server.verify();
    }

    @Test
    void retriesOnceAfterAShortThrottle() {
        HttpHeaders h = new HttpHeaders();
        h.add(HttpHeaders.RETRY_AFTER, "1");
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(h));
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT)).andRespond(withSuccess(fixture("series"), MediaType.APPLICATION_JSON));
        assertThat(client.series(4968)).isPresent();
        server.verify();
    }

    @Test
    void otherQueryErrorsAreUnavailable() {
        server.expect(requestTo(HardcoverCatalogClient.ENDPOINT))
                .andRespond(withSuccess("{\"errors\":[{\"message\":\"field 'x' not found in type: 'books'\"}]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.series(1)).isInstanceOfSatisfying(CatalogUnavailableException.class,
                e -> assertThat(e.reason()).isEqualTo(Reason.UNAVAILABLE));
    }
}
