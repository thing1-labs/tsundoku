package org.booklore.tsundoku.catalog;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.settings.MetadataProviderSettings;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Tsundoku (hl-67n.60): ComicVine as a second catalogue for comics Hardcover doesn't list. Uses
 * the key in Settings → Metadata → ComicVine (the same one upstream's comic metadata fetch uses).
 *
 * <p>ComicVine takes the key as a query parameter, so request URLs carry it: nothing here logs a
 * URL or an exception message (RestClient's include the URL), only the exception type.
 */
@Slf4j
@Component
public class ComicVineCatalogClient {

    private static final String BASE = "https://comicvine.gamespot.com/api";
    private static final String USER_AGENT = "Tsundoku (self-hosted book server)";
    private static final String VOLUME_FIELDS = "id,name,publisher,start_year,count_of_issues,site_detail_url";
    private static final String ISSUE_FIELDS = "id,name,issue_number,cover_date,image,site_detail_url";
    private static final int PAGE = 100;
    /** Ten pages: long runs (Detective Comics has 1000+ issues) are cut rather than spend the hour's share. */
    static final int MAX_ISSUES = 1000;
    private static final int STATUS_OK = 1;
    private static final int STATUS_BAD_KEY = 100;
    private static final int STATUS_RATE_LIMIT = 107;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final AppSettingService appSettingService;
    private final ComicVineLimit limit;

    @Autowired
    public ComicVineCatalogClient(RestClient restClient, ObjectMapper objectMapper, AppSettingService appSettingService) {
        this(restClient, objectMapper, appSettingService, Clock.systemUTC());
    }

    ComicVineCatalogClient(RestClient restClient, ObjectMapper objectMapper, AppSettingService appSettingService, Clock clock) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.appSettingService = appSettingService;
        this.limit = new ComicVineLimit(clock);
    }

    public boolean isConfigured() {
        return key().isPresent();
    }

    /** Volumes whose name matches, most relevant first. */
    public List<Catalog.Series> searchVolumes(String name, int max) {
        JsonNode body = get("/search/", Map.of("resources", "volume", "query", name, "field_list", VOLUME_FIELDS,
                "limit", Math.min(max, 20)));
        return ComicVineMapper.volumes(body.path("results"));
    }

    /** A volume and its issues, or empty when ComicVine has no such volume. */
    public Optional<Catalog.SeriesDetail> volume(long id) {
        JsonNode v = get("/volume/4050-" + id + "/", Map.of("field_list", VOLUME_FIELDS)).path("results");
        if (!v.path("id").isNumber()) {
            return Optional.empty();
        }
        List<JsonNode> issues = new ArrayList<>();
        for (int offset = 0; offset < MAX_ISSUES; offset += PAGE) {
            JsonNode page = get("/issues/", Map.of("filter", "volume:" + id, "field_list", ISSUE_FIELDS,
                    "limit", PAGE, "offset", offset));
            page.path("results").forEach(issues::add);
            if (page.path("results").size() < PAGE || issues.size() >= page.path("number_of_total_results").asInt(0)) {
                break;
            }
        }
        return Optional.of(ComicVineMapper.detail(v, issues));
    }

    private JsonNode get(String path, Map<String, Object> params) {
        String key = key().orElseThrow(() -> new CatalogUnavailableException(Reason.NOT_CONFIGURED,
                "ComicVine is not set up (Settings → Metadata → ComicVine)"));
        limit.beforeRequest();
        Map<String, Object> all = new LinkedHashMap<>(params);
        all.put("format", "json");
        all.put("api_key", key);
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(BASE).path(path);
        all.forEach((k, v) -> uri.queryParam(k, v));
        Reply reply;
        try {
            reply = restClient.get()
                    .uri(uri.encode().build().toUri())
                    .header(HttpHeaders.USER_AGENT, USER_AGENT)
                    .exchange((req, res) -> new Reply(res.getStatusCode().value(), HardcoverCatalogClient.readCapped(res.getBody())));
        } catch (RuntimeException e) {
            log.warn("ComicVine request failed ({})", e.getClass().getSimpleName());
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "ComicVine could not be reached");
        }
        int status = reply.status();
        String body = reply.body();
        if (status == 401) {
            throw new CatalogUnavailableException(Reason.KEY_REJECTED, "ComicVine rejected the key");
        }
        if (status == 420 || status == 429) {
            limit.onThrottled();
            throw new CatalogUnavailableException(Reason.RATE_LIMITED, "ComicVine asked us to slow down");
        }
        if (status >= 300 || body == null) {
            log.warn("ComicVine answered HTTP {}{}", status, body == null ? " (reply too large)" : "");
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "ComicVine answered HTTP " + status);
        }
        JsonNode json;
        try {
            json = objectMapper.readTree(body);
        } catch (RuntimeException e) {
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "ComicVine sent a reply we can't read");
        }
        int code = json.path("status_code").asInt(-1);
        if (code == STATUS_BAD_KEY) {
            throw new CatalogUnavailableException(Reason.KEY_REJECTED, "ComicVine rejected the key");
        }
        if (code == STATUS_RATE_LIMIT) {
            limit.onThrottled();
            throw new CatalogUnavailableException(Reason.RATE_LIMITED, "ComicVine asked us to slow down");
        }
        if (code != STATUS_OK && code != 101) { // 101: no such object, answered as an empty result
            log.warn("ComicVine status {}", code);
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "ComicVine could not answer that request");
        }
        return json;
    }

    private Optional<String> key() {
        var settings = appSettingService.getAppSettings();
        MetadataProviderSettings providers = settings == null ? null : settings.getMetadataProviderSettings();
        MetadataProviderSettings.Comicvine cv = providers == null ? null : providers.getComicvine();
        if (cv == null || cv.getApiKey() == null || cv.getApiKey().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(cv.getApiKey().trim());
    }

    private record Reply(int status, String body) {
    }
}
