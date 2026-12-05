/*
 * Tsundoku (AGPL-3.0). The GraphQL queries below are adapted from Bindery's Hardcover client
 * (https://github.com/vavallee/bindery, internal/metadata/hardcover), Copyright (c) 2026 vavallee,
 * MIT License: see licenses/Bindery-MIT.txt.
 */
package org.booklore.tsundoku.catalog;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.settings.MetadataProviderSettings;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.tsundoku.catalog.Catalog.*;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.util.*;

/**
 * Hardcover's catalogue: search, author works, series, editions, and a user's Want to Read list.
 *
 * <p>Uses the app-wide key from Settings → Metadata → Hardcover for the catalogue and the user's
 * own key (Hardcover sync settings) for their list. Every key gets its own {@link HardcoverRateLimit}.
 * Keys are never logged.
 */
@Slf4j
@Component
public class HardcoverCatalogClient {

    static final String ENDPOINT = "https://api.hardcover.app/v1/graphql";
    private static final int WORKS_PAGE = 100;
    private static final int WORKS_MAX = 300;
    private static final String USER_AGENT = "Tsundoku (self-hosted book server)";
    /** Ids per books()/authors() request: keeps each query, and its reply, a predictable size. */
    static final int MAX_IDS = 50;
    /**
     * Most editions fetched per book. A book with more is cut off, so callers must not treat an
     * identifier missing from a full-size list as foreign (Fix Match, hl-67n.24).
     */
    public static final int EDITION_LIMIT = 200;
    /**
     * Largest reply read. The biggest real one, a 500-book Want to Read shelf, is about 0.5 MB;
     * the cap stops a broken or hostile reply from filling the heap (hl-67n.24).
     */
    static final int MAX_REPLY_BYTES = 4 * 1024 * 1024;
    /**
     * Hasura's codes for a key it would not accept. Matching on these, or on wording only an auth
     * failure uses, keeps a query error that merely mentions "token" from reading as "key
     * rejected" (hl-67n.24).
     */
    private static final Set<String> KEY_ERROR_CODES = Set.of("invalid-jwt", "invalid-headers", "access-denied");
    private static final List<String> KEY_ERROR_WORDS =
            List.of("jwt", "unauthor", "verify token", "invalid token", "expired token", "token expired", "authorization header");

    /** Only books the person wrote: Hardcover leaves the main author's role empty or "Author". */
    private static final String AUTHOR_ROLE_FILTER =
            "_or: [{contribution: {_is_null: true}}, {contribution: {_eq: \"\"}}, {contribution: {_in: [\"Author\", \"author\", \"AUTHOR\"]}}]";

    static final String BOOK_FIELDS = """
            id title subtitle slug description image { url } release_year rating users_count compilation
            default_audio_edition_id default_ebook_edition_id
            book_series(order_by: {position: asc}) { position details series { id name author { id } } }
            contributions { contribution author { id name } }
            %s""".formatted(HardcoverCatalogClient.LANGS);

    /** Tsundoku: one edition per language a book comes in, for the language filter (hl-67n.25). */
    static final String LANGS = "langs: editions(distinct_on: language_id, order_by: {language_id: asc}, "
            + "where: {language_id: {_is_null: false}}) { language { code2 code3 } }";

    private static final String SEARCH = """
            query Search($q: String!, $type: String!, $n: Int!) {
              search(query: $q, query_type: $type, per_page: $n, page: 1) { results }
            }""";

    private static final String AUTHOR = """
            query Author($id: Int!) {
              authors(where: {id: {_eq: $id}}, limit: 1) { id name slug bio image { url } books_count }
            }""";

    /** Profiles only (no works): bio and photo for several authors in one request. */
    private static final String AUTHORS_BY_ID = """
            query AuthorsById($ids: [Int!]!) {
              authors(where: {id: {_in: $ids}}) { id name slug bio image { url } books_count }
            }""";

    private static final String AUTHOR_WORKS = """
            query AuthorWorks($id: Int!, $limit: Int!, $offset: Int!) {
              books(where: {canonical_id: {_is_null: true}, contributions: {author: {id: {_eq: $id}}, %s}},
                    limit: $limit, offset: $offset, order_by: {users_count: desc}) { %s }
            }""".formatted(AUTHOR_ROLE_FILTER, BOOK_FIELDS);

    private static final String SERIES = """
            query Series($id: Int!) {
              series_by_pk(id: $id) {
                id name slug author { id name } books_count primary_books_count
                book_series(order_by: [{position: asc}, {book: {users_count: desc_nulls_last}}],
                            where: {book: {canonical_id: {_is_null: true},
                                           _or: [{compilation: {_eq: false}}, {compilation: {_is_null: true}}]}}) {
                  position details
                  book { id title subtitle slug description image { url } release_year rating users_count compilation
                         default_audio_edition_id default_ebook_edition_id contributions { contribution author { id name } }
                         editions(limit: 25, order_by: {users_count: desc_nulls_last}) { isbn_10 isbn_13 asin title }
                         %s }
                }
              }
            }""".formatted(LANGS);

    private static final String BOOKS_BY_ID = """
            query Books($ids: [Int!]!) {
              books(where: {id: {_in: $ids}}) { %s }
            }""".formatted(BOOK_FIELDS);

    private static final String EDITIONS = """
            query Editions($id: Int!) {
              editions(where: {book_id: {_eq: $id}}, limit: %d, order_by: {users_count: desc}) {
                id isbn_10 isbn_13 asin publisher { name } release_year physical_format edition_format pages
                image { url } language { language } reading_format { format } audio_seconds
                contributions { contribution author { name } }
              }
            }""".formatted(EDITION_LIMIT);

    private static final String WANT_TO_READ = """
            query WantToRead($limit: Int!) {
              me { user_books(where: {status_id: {_eq: 1}}, limit: $limit, order_by: {id: desc}) { book { %s } } }
            }""".formatted(BOOK_FIELDS);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final AppSettingService appSettingService;
    private final HardcoverLimits limits;
    private final UserLookupAllowance allowance;

    @Autowired
    public HardcoverCatalogClient(RestClient restClient, ObjectMapper objectMapper, AppSettingService appSettingService,
                                  HardcoverLimits limits, UserLookupAllowance allowance) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.appSettingService = appSettingService;
        this.limits = limits;
        this.allowance = allowance;
    }

    /** Stand-alone, with its own limiter and no per-user cap. */
    public HardcoverCatalogClient(RestClient restClient, ObjectMapper objectMapper, AppSettingService appSettingService) {
        this(restClient, objectMapper, appSettingService, Clock.systemUTC());
    }

    HardcoverCatalogClient(RestClient restClient, ObjectMapper objectMapper, AppSettingService appSettingService, Clock clock) {
        this(restClient, objectMapper, appSettingService, new HardcoverLimits(clock), UserLookupAllowance.unlimited());
    }

    // ---- catalogue (app key) -------------------------------------------------------------------

    public boolean isConfigured() {
        return appKey().isPresent();
    }

    /** Daily quota left on the app key, as last reported by Hardcover (null = not known yet). */
    public HardcoverRateLimit.Snapshot quota() {
        return appKey().map(k -> limitFor(k).snapshot()).orElse(new HardcoverRateLimit.Snapshot(null, null));
    }

    public List<Author> searchAuthors(String q, int n) {
        return search(q, "Author", n).stream().map(HardcoverMapper::searchAuthor).toList();
    }

    public List<Series> searchSeries(String q, int n) {
        return search(q, "Series", n).stream().map(HardcoverMapper::searchSeries).toList();
    }

    public List<Book> searchBooks(String q, int n) {
        return search(q, "Book", n).stream().map(HardcoverMapper::searchBook).toList();
    }

    public Optional<AuthorDetail> author(long id) {
        JsonNode authors = query(requireAppKey(), AUTHOR, Map.of("id", id)).path("authors");
        if (authors.isEmpty()) {
            return Optional.empty();
        }
        List<Book> works = new ArrayList<>();
        for (int offset = 0; offset < WORKS_MAX; offset += WORKS_PAGE) {
            JsonNode page = query(requireAppKey(), AUTHOR_WORKS, Map.of("id", id, "limit", WORKS_PAGE, "offset", offset)).path("books");
            page.forEach(b -> works.add(HardcoverMapper.book(b)));
            if (page.size() < WORKS_PAGE) {
                break;
            }
        }
        return Optional.of(new AuthorDetail(HardcoverMapper.author(authors.get(0)), works));
    }

    /** Author profiles (name, bio, photo) without their works; at most 50 ids per call. */
    public List<Author> authors(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        if (ids.size() > MAX_IDS) {
            throw new IllegalArgumentException("At most " + MAX_IDS + " author ids per request");
        }
        List<Author> out = new ArrayList<>();
        query(requireAppKey(), AUTHORS_BY_ID, Map.of("ids", List.copyOf(ids))).path("authors")
                .forEach(a -> out.add(HardcoverMapper.author(a)));
        return out;
    }

    public Optional<SeriesDetail> series(long id) {
        JsonNode s = query(requireAppKey(), SERIES, Map.of("id", id)).path("series_by_pk");
        return s.isMissingNode() || s.isNull() ? Optional.empty() : Optional.of(HardcoverMapper.seriesDetail(s));
    }

    /** Books by id; at most {@link #MAX_IDS} per call (CatalogService chunks larger lists). */
    public List<Book> books(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        if (ids.size() > MAX_IDS) {
            throw new IllegalArgumentException("At most " + MAX_IDS + " books per request");
        }
        List<Book> out = new ArrayList<>();
        query(requireAppKey(), BOOKS_BY_ID, Map.of("ids", List.copyOf(ids))).path("books")
                .forEach(b -> out.add(HardcoverMapper.book(b)));
        return out;
    }

    public List<Edition> editions(long bookId) {
        List<Edition> out = new ArrayList<>();
        query(requireAppKey(), EDITIONS, Map.of("id", bookId)).path("editions")
                .forEach(e -> out.add(HardcoverMapper.edition(e)));
        return out;
    }

    // ---- a user's own list (user key) ----------------------------------------------------------

    /** The user's Hardcover "Want to Read" shelf, newest first. Needs a key with read:library. */
    public List<Book> wantToRead(String userKey, int limit) {
        String key = cleanKey(userKey).orElseThrow(() -> new CatalogUnavailableException(Reason.NOT_CONFIGURED,
                "No Hardcover key in your Hardcover sync settings"));
        JsonNode me = query(key, WANT_TO_READ, Map.of("limit", limit)).path("me");
        // Hasura returns "me" as a one-element list.
        JsonNode user = me.isArray() ? me.path(0) : me;
        List<Book> out = new ArrayList<>();
        user.path("user_books").forEach(ub -> {
            JsonNode b = ub.path("book");
            if (!b.isMissingNode() && !b.isNull()) {
                out.add(HardcoverMapper.book(b));
            }
        });
        return out;
    }

    // ---- transport -----------------------------------------------------------------------------

    private List<JsonNode> search(String q, String type, int n) {
        if (q == null || q.isBlank()) {
            return List.of();
        }
        JsonNode results = query(requireAppKey(), SEARCH, Map.of("q", q.trim(), "type", type, "n", Math.clamp(n, 1, 25)))
                .path("search").path("results");
        return HardcoverMapper.searchDocuments(results);
    }

    JsonNode query(String key, String gql, Map<String, Object> variables) {
        HardcoverRateLimit limit = limitFor(key);
        if (appKey().filter(key::equals).isPresent()) {
            allowance.spend(); // the shared key; a user's own key is their own quota
        }
        for (int attempt = 0; ; attempt++) {
            limit.beforeRequest();
            Reply reply;
            try {
                reply = restClient.post()
                        .uri(ENDPOINT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .header(HttpHeaders.USER_AGENT, USER_AGENT)
                        .body(Map.of("query", gql, "variables", variables))
                        .exchange((req, res) -> new Reply(res.getStatusCode().value(),
                                res.getHeaders().getOrEmpty("RateLimit"),
                                res.getHeaders().getFirst(HttpHeaders.RETRY_AFTER),
                                readCapped(res.getBody())));
            } catch (CatalogUnavailableException e) {
                throw e;
            } catch (RuntimeException e) {
                log.warn("Hardcover request failed: {}", e.getMessage());
                throw new CatalogUnavailableException(Reason.UNAVAILABLE, "Hardcover could not be reached");
            }
            limit.observe(reply.rateLimit());
            try {
                return interpret(reply, limit);
            } catch (CatalogUnavailableException e) {
                if (e.reason() == Reason.RATE_LIMITED && attempt == 0) {
                    continue; // beforeRequest() waits out the hold, once
                }
                throw e;
            }
        }
    }

    private JsonNode interpret(Reply reply, HardcoverRateLimit limit) {
        int status = reply.status();
        if (status == 401 || status == 403) {
            throw new CatalogUnavailableException(Reason.KEY_REJECTED,
                    status == 403 ? "Hardcover key is missing a permission (scope)" : "Hardcover rejected the key");
        }
        if (status == 429) {
            HardcoverRateLimit.Snapshot q = limit.snapshot();
            if (q.dailyRemaining() != null && q.dailyRemaining() == 0) {
                throw new CatalogUnavailableException(Reason.QUOTA_EXHAUSTED, "Hardcover's daily request quota is used up",
                        q.dailyResetAt());
            }
            limit.onThrottled(parseLong(reply.retryAfter()));
            throw new CatalogUnavailableException(Reason.RATE_LIMITED, "Hardcover asked us to slow down");
        }
        if (status >= 300) {
            log.warn("Hardcover answered HTTP {}", status);
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "Hardcover answered HTTP " + status);
        }
        if (reply.body() == null) {
            log.warn("Hardcover sent a reply larger than {} bytes; not read", MAX_REPLY_BYTES);
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "Hardcover sent a reply too large to read");
        }
        JsonNode body;
        try {
            body = objectMapper.readTree(reply.body());
        } catch (RuntimeException e) {
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "Hardcover sent a reply we can't read");
        }
        JsonNode errors = body.path("errors");
        if (!errors.isEmpty() || (body.has("error") && !body.has("data"))) {
            String message = errors.isEmpty() ? HardcoverMapper.str(body, "error") : HardcoverMapper.str(errors.get(0), "message");
            String lower = message == null ? "" : message.toLowerCase(Locale.ROOT);
            String code = errors.isEmpty() ? null : HardcoverMapper.str(errors.get(0).path("extensions"), "code");
            if ((code != null && KEY_ERROR_CODES.contains(code)) || KEY_ERROR_WORDS.stream().anyMatch(lower::contains)) {
                throw new CatalogUnavailableException(Reason.KEY_REJECTED, "Hardcover rejected the key");
            }
            if (lower.contains("throttl") || lower.contains("rate limit")) {
                limit.onThrottled(null);
                throw new CatalogUnavailableException(Reason.RATE_LIMITED, "Hardcover asked us to slow down");
            }
            log.warn("Hardcover query error: {}", message == null ? "(no message)" : message.substring(0, Math.min(200, message.length())));
            throw new CatalogUnavailableException(Reason.UNAVAILABLE, "Hardcover could not answer that query");
        }
        return body.path("data");
    }

    private String requireAppKey() {
        return appKey().orElseThrow(() -> new CatalogUnavailableException(Reason.NOT_CONFIGURED,
                "Hardcover is not set up (Settings → Metadata → Hardcover)"));
    }

    private Optional<String> appKey() {
        var settings = appSettingService.getAppSettings();
        MetadataProviderSettings providers = settings == null ? null : settings.getMetadataProviderSettings();
        MetadataProviderSettings.Hardcover hc = providers == null ? null : providers.getHardcover();
        if (hc == null || !hc.isEnabled()) {
            return Optional.empty();
        }
        return cleanKey(hc.getApiKey());
    }

    private static Optional<String> cleanKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String k = raw.trim();
        // Match "Bearer" as a whole word after the trim: a field holding only "Bearer " must count
        // as empty, not as the key "Bearer" (found by HardcoverCatalogClientQueriesTest, hl-67n.24).
        if (k.regionMatches(true, 0, "Bearer", 0, 6) && (k.length() == 6 || Character.isWhitespace(k.charAt(6)))) {
            k = k.substring(6).trim();
        }
        return k.isEmpty() ? Optional.empty() : Optional.of(k);
    }

    private HardcoverRateLimit limitFor(String key) {
        return limits.forKey(key);
    }

    private static Long parseLong(String s) {
        try {
            return s == null ? null : Long.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The body as text, or null when it is larger than {@link #MAX_REPLY_BYTES}. */
    static String readCapped(InputStream in) throws IOException {
        byte[] bytes = in.readNBytes(MAX_REPLY_BYTES + 1);
        return bytes.length > MAX_REPLY_BYTES ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private record Reply(int status, List<String> rateLimit, String retryAfter, String body) {
    }
}
