package org.booklore.tsundoku.catalog;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.booklore.model.dto.settings.AppSettings;
import org.booklore.model.dto.settings.MetadataProviderSettings;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.hamcrest.Matchers.startsWith;

class ComicVineCatalogClientTest {

    private static final String KEY = "not-a-real-key";

    private MockRestServiceServer server;
    private ComicVineCatalogClient client;
    private final MetadataProviderSettings.Comicvine cv = new MetadataProviderSettings.Comicvine();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void setUp() {
        cv.setApiKey(KEY);
        MetadataProviderSettings providers = new MetadataProviderSettings();
        providers.setComicvine(cv);
        AppSettingService settings = mock(AppSettingService.class);
        when(settings.getAppSettings()).thenReturn(AppSettings.builder().metadataProviderSettings(providers).build());
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new ComicVineCatalogClient(builder.build(), JsonMapper.builder().build(), settings, new Ticking());
        logs.start();
        ((Logger) LoggerFactory.getLogger(ComicVineCatalogClient.class)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(ComicVineCatalogClient.class)).detachAppender(logs);
    }

    @Test
    void readsAVolumeAndItsIssuesInOrder() {
        server.expect(requestTo(startsWith("https://comicvine.gamespot.com/api/volume/4050-12345/")))
                .andExpect(queryParam("api_key", KEY))
                .andRespond(withSuccess(ComicVineMapperTest.VOLUME, MediaType.APPLICATION_JSON));
        server.expect(requestTo(startsWith("https://comicvine.gamespot.com/api/issues/")))
                .andExpect(queryParam("filter", "volume:12345"))
                .andRespond(withSuccess(ComicVineMapperTest.ISSUES, MediaType.APPLICATION_JSON));

        var detail = client.volume(12345).orElseThrow();

        assertThat(detail.series().id()).isEqualTo("comicvine:4050-12345");
        assertThat(detail.entries()).extracting(e -> e.book().title())
                .containsExactly("Adventure Time #1", "Adventure Time #2: Second", "Adventure Time #10", "Adventure Time #1.MU");
        server.verify();
    }

    @Test
    void aRejectedKeyOrARateLimitSaysSoAndNeverShowsTheKey() {
        server.expect(requestTo(startsWith("https://comicvine.gamespot.com/api/search/")))
                .andRespond(withSuccess("{\"status_code\":100,\"error\":\"Invalid API Key\",\"results\":[]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.searchVolumes("Adventure Time", 10))
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> assertThat(e.reason()).isEqualTo(Reason.KEY_REJECTED))
                .message().doesNotContain(KEY);

        server.reset();
        server.expect(requestTo(startsWith("https://comicvine.gamespot.com/api/search/")))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThatThrownBy(() -> client.searchVolumes("Adventure Time", 10))
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> assertThat(e.reason()).isEqualTo(Reason.RATE_LIMITED));
    }

    @Test
    void aNetworkErrorIsLoggedWithoutTheUrl() {
        server.expect(requestTo(startsWith("https://comicvine.gamespot.com/api/search/")))
                .andRespond(r -> {
                    throw new IOException("I/O error on GET request for " + r.getURI());
                });
        assertThatThrownBy(() -> client.searchVolumes("Adventure Time", 10))
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> assertThat(e.reason()).isEqualTo(Reason.UNAVAILABLE))
                .message().doesNotContain(KEY);
        assertThat(logs.list).isNotEmpty()
                .allSatisfy(l -> assertThat(l.getFormattedMessage()).doesNotContain(KEY).doesNotContain("api_key"));
    }

    @Test
    void withoutAKeyItIsNotConfigured() {
        cv.setApiKey(" ");
        assertThat(client.isConfigured()).isFalse();
        assertThatThrownBy(() -> client.searchVolumes("x", 1))
                .isInstanceOfSatisfying(CatalogUnavailableException.class, e -> assertThat(e.reason()).isEqualTo(Reason.NOT_CONFIGURED));
    }

    /** Moves ten seconds on every read, so the limiter's spacing never sleeps in a test. */
    static final class Ticking extends Clock {
        private Instant now = Instant.parse("2026-12-03T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public synchronized Instant instant() {
            now = now.plus(Duration.ofSeconds(10));
            return now;
        }
    }
}
