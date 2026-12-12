package org.booklore.tsundoku.publicdomain;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.service.watcher.LibraryFileEventProcessor;
import org.booklore.tsundoku.gallery.GalleryService;
import org.booklore.tsundoku.gallery.GalleryService.RunSettings;
import org.booklore.tsundoku.gallery.SafeFetcher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Public domain ebooks (hl-67n.105.4). Users browse what the sources offer and add one book at a time; no admin
 * approval, as long as the library's disk has room (Jarod, 12-08). Files are fetched one at a time, in the order
 * they were asked for, into the library the admin chose on the integration's panel.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PublicDomainService {

    public static final String MANIFEST_ID = "public-domain-ebooks";
    /** hl-67n.105.5: audiobooks are a second integration; its sources join the same page. */
    public static final String AUDIO_MANIFEST_ID = "public-domain-audiobooks";
    static final long GIB = 1024L * 1024 * 1024;
    /** Gutenberg's catalogue does not give file sizes; an EPUB is rarely above this. */
    static final long SIZE_ESTIMATE = 25L * 1024 * 1024;
    static final long MAX_FILE = 200L * 1024 * 1024;
    static final long MAX_CATALOG = 64L * 1024 * 1024;
    static final Duration CATALOG_AGE = Duration.ofDays(7);
    /** After a failed catalogue fetch, wait this long before trying again on its own. */
    static final Duration RETRY_AFTER = Duration.ofHours(6);
    static final int PAGE = 50;
    /** The sources built so far, in the order users see them. */
    static final List<String> BUILT = List.of(GutenbergCatalog.SOURCE, Wikisource.SOURCE, StandardEbooks.SOURCE);
    /** The audiobook sources built so far (hl-67n.105.5); Internet Archive is where LibriVox keeps its files. */
    static final List<String> AUDIO_BUILT = List.of(LibriVox.SOURCE);
    /** One LibriVox MP3 is a section, rarely above this. */
    static final long MAX_TRACK = 300L * 1024 * 1024;
    /** A pause between LibriVox catalogue pages: it is a volunteer project. */
    static final Duration LIBRIVOX_PAUSE = Duration.ofSeconds(2);

    /** CANCELLED: still waiting when its integration was switched off or removed (hl-67n.106.1.24); it can be added again. */
    public enum State { QUEUED, DOWNLOADING, DONE, FAILED, CANCELLED }

    public record Title(String source, String id, String title, String authors, String language, String subjects,
                        String issued, String state) {
    }

    /**
     * {@code sources}: the switched-on sources a user can choose from, in a fixed order. {@code linkOnly}: the books
     * can be opened at the source but not added here (Standard Ebooks without a Patrons Circle e-mail).
     */
    public record Page(String source, List<String> sources, List<Title> titles, boolean more, Catalog catalog, String unavailable,
                       boolean linkOnly) {
    }

    public record Catalog(String source, Instant fetchedAt, int titles, String lastError, boolean refreshing) {
    }

    public record Download(long id, String source, String sourceId, String title, String authors, String state,
                           String message, Instant createdAt, Instant updatedAt) {
    }

    private final GalleryService gallery;
    private final SafeFetcher fetcher;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final AuthenticationService auth;
    private final LibraryFileEventProcessor importer;
    private final Clock clock = Clock.systemUTC();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "tsundoku-public-domain");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean refreshing = new AtomicBoolean();

    @PostConstruct
    void resumeQueue() {
        // A restart in the middle of a download: start it again; the half file was never moved into place.
        // On the worker, not here: start-up must not wait for, or fail on, this.
        worker.execute(() -> {
            try {
                tx.executeWithoutResult(t -> jdbc.update(
                        "UPDATE tsundoku_pd_download SET state = 'QUEUED', updated_at = ? WHERE state = 'DOWNLOADING'", now()));
                drain();
            } catch (RuntimeException e) {
                log.warn("Could not resume the public domain queue: {}", e.toString());
            }
        });
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    // ---- browsing

    /** Whether public domain books are offered at all: an integration for them is added and switched on (hl-67n.106.1.12). */
    public boolean available() {
        return gallery.runSettings(MANIFEST_ID).isPresent() || gallery.runSettings(AUDIO_MANIFEST_ID).isPresent();
    }

    public Page search(String source, String query, String language, int page) {
        RunSettings ebooks = gallery.runSettings(MANIFEST_ID).orElse(null);
        RunSettings audio = gallery.runSettings(AUDIO_MANIFEST_ID).orElse(null);
        if (ebooks == null && audio == null) {
            return new Page(null, List.of(), List.of(), false, null, "notAdded", false);
        }
        List<String> on = new ArrayList<>();
        if (ebooks != null) {
            BUILT.stream().filter(x -> Boolean.TRUE.equals(ebooks.sources().get(x))).forEach(on::add);
        }
        if (audio != null) {
            AUDIO_BUILT.stream().filter(x -> Boolean.TRUE.equals(audio.sources().get(x))).forEach(on::add);
        }
        if (on.isEmpty()) {
            return new Page(null, on, List.of(), false, null, "noSources", false);
        }
        String src = on.contains(source) ? source : on.getFirst();
        RunSettings run = AUDIO_BUILT.contains(src) ? audio : ebooks;
        if (Wikisource.SOURCE.equals(src)) {
            return searchWikisource(run, on, query, page);
        }
        if (StandardEbooks.SOURCE.equals(src)) {
            return searchStandardEbooks(run, on, query, page);
        }
        // Gutenberg and LibriVox: a stored copy of the catalogue, searched here
        Catalog catalog = catalog(src);
        if (catalog.fetchedAt() == null || catalog.fetchedAt().isBefore(clock.instant().minus(CATALOG_AGE))) {
            refreshSoon(src);
            catalog = catalog(src);
        }
        String q = query == null ? "" : query.strip();
        int offset = Math.max(0, page) * PAGE;
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT t.source, t.source_id, t.title, t.authors, t.language, t.subjects, t.issued,
                       (SELECT d.state FROM tsundoku_pd_download d WHERE d.source = t.source AND d.source_id = t.source_id
                        ORDER BY d.id DESC LIMIT 1) AS state
                FROM tsundoku_pd_title t WHERE t.source = ?""");
        args.add(src);
        CatalogSearch search = CatalogSearch.of(q);
        sql.append(search.where());
        args.addAll(search.whereArgs());
        if (language != null && language.matches("[a-z]{2,3}")) {
            sql.append(" AND t.language = ?");
            args.add(language);
        }
        sql.append(search.order()).append(" LIMIT ? OFFSET ?");
        args.addAll(search.orderArgs());
        args.add(PAGE + 1);
        args.add(offset);
        List<Title> rows = jdbc.query(sql.toString(), (rs, i) -> new Title(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8)), args.toArray());
        boolean more = rows.size() > PAGE;
        return new Page(src, on, more ? rows.subList(0, PAGE) : rows, more, catalog, null, false);
    }

    /** Live search on Wikisource: nothing is kept here but what users add. */
    private Page searchWikisource(RunSettings run, List<String> on, String query, int page) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty()) {
            return new Page(Wikisource.SOURCE, on, List.of(), false, null, null, false); // no browsing a whole wiki
        }
        byte[] body;
        try {
            body = fetcher.get(allowed(run, Wikisource.searchUrl(q, Math.max(0, page) * Wikisource.PAGE)), 2 * 1024 * 1024);
        } catch (RuntimeException e) {
            log.warn("Wikisource search failed: {}", e.toString());
            return new Page(Wikisource.SOURCE, on, List.of(), false, null, "sourceDown", false);
        }
        List<Wikisource.Hit> hits = Wikisource.hits(json, body);
        List<Title> titles = new ArrayList<>();
        for (Wikisource.Hit h : hits) {
            List<String> st = jdbc.queryForList("""
                    SELECT state FROM tsundoku_pd_download WHERE source = ? AND source_id = ? ORDER BY id DESC LIMIT 1""",
                    String.class, Wikisource.SOURCE, h.id());
            titles.add(new Title(Wikisource.SOURCE, h.id(), h.title(), "", "en", "", null, st.isEmpty() ? null : st.getFirst()));
        }
        return new Page(Wikisource.SOURCE, on, titles, Wikisource.more(json, body), null, null, false);
    }

    /**
     * Standard Ebooks: with a Patrons Circle e-mail, a live search of the whole catalogue, and what it lists is kept
     * as catalogue rows so {@link #add} can check a book against them; without one, the public new-releases feed
     * (filtered here by the query), with links only.
     */
    private Page searchStandardEbooks(RunSettings run, List<String> on, String query, int page) {
        String email = StandardEbooks.email(run.secrets());
        String q = query == null ? "" : query.strip();
        List<StandardEbooks.Entry> entries;
        try {
            byte[] body = email == null
                    ? fetcher.get(allowed(run, StandardEbooks.NEW_RELEASES), 4 * 1024 * 1024, StandardEbooks.headers(null, true))
                    : fetcher.get(allowed(run, StandardEbooks.searchUrl(q, page)), 8 * 1024 * 1024, StandardEbooks.headers(email, true));
            entries = StandardEbooks.entries(body);
        } catch (RuntimeException e) {
            log.warn("Standard Ebooks feed failed: {}", e.toString());
            // 401: the site did not take the e-mail (not a Patrons Circle member, or a typo)
            String why = email != null && String.valueOf(e.getMessage()).contains("answered 401") ? "loginRefused" : "sourceDown";
            return new Page(StandardEbooks.SOURCE, on, List.of(), false, null, why, email == null);
        }
        if (email == null && !q.isEmpty()) {
            String low = q.toLowerCase(Locale.ROOT);
            entries = entries.stream().filter(x -> x.title().toLowerCase(Locale.ROOT).contains(low)
                    || x.authors().toLowerCase(Locale.ROOT).contains(low)).toList();
        }
        if (email != null && !entries.isEmpty()) {
            List<StandardEbooks.Entry> seen = entries;
            tx.executeWithoutResult(t -> {
                for (StandardEbooks.Entry x : seen) {
                    jdbc.update("""
                            INSERT INTO tsundoku_pd_title (source, source_id, title, authors, language, subjects, issued)
                            VALUES (?, ?, ?, ?, 'en', '', NULL)
                            ON DUPLICATE KEY UPDATE title = VALUES(title), authors = VALUES(authors)""",
                            StandardEbooks.SOURCE, StandardEbooks.toId(x.slug()), x.title(), x.authors());
                }
            });
        }
        List<Title> titles = new ArrayList<>();
        for (StandardEbooks.Entry x : entries) {
            String id = StandardEbooks.toId(x.slug());
            List<String> st = jdbc.queryForList("""
                    SELECT state FROM tsundoku_pd_download WHERE source = ? AND source_id = ? ORDER BY id DESC LIMIT 1""",
                    String.class, StandardEbooks.SOURCE, id);
            titles.add(new Title(StandardEbooks.SOURCE, id, x.title(), x.authors(), "en", "", null, st.isEmpty() ? null : st.getFirst()));
        }
        boolean more = email != null && entries.size() >= StandardEbooks.PAGE;
        return new Page(StandardEbooks.SOURCE, on, titles, more, null, null, email == null);
    }

    /** The URL, if its host is one the integration declared; the manifest is the list of places it may contact. */
    private static String allowed(RunSettings run, String url) {
        String host = java.net.URI.create(url).getHost();
        if (host == null || !hosts(run).contains(host.toLowerCase(Locale.ROOT))) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The integration does not declare " + host);
        }
        return url;
    }

    public Catalog catalog(String source) {
        List<Catalog> c = jdbc.query("SELECT fetched_at, titles, last_error FROM tsundoku_pd_catalog WHERE source = ?",
                (rs, i) -> new Catalog(source, instant(rs.getTimestamp(1)), rs.getInt(2), rs.getString(3), refreshing.get()),
                source);
        return c.isEmpty() ? new Catalog(source, null, 0, null, refreshing.get()) : c.getFirst();
    }

    /** Fetches a catalogue in the background unless one is fetching already or this one failed a short while ago. */
    void refreshSoon(String source) {
        List<Timestamp> tried = jdbc.queryForList("SELECT tried_at FROM tsundoku_pd_catalog WHERE source = ? AND last_error IS NOT NULL",
                Timestamp.class, source);
        if (!tried.isEmpty() && tried.getFirst() != null && tried.getFirst().toInstant().isAfter(clock.instant().minus(RETRY_AFTER))) {
            return;
        }
        if (refreshing.compareAndSet(false, true)) {
            worker.execute(() -> {
                try {
                    if (LibriVox.SOURCE.equals(source)) {
                        refreshLibriVox();
                    } else {
                        refreshGutenberg();
                    }
                } finally {
                    refreshing.set(false);
                }
            });
        }
    }

    @Scheduled(cron = "0 15 5 * * SUN")
    void weekly() {
        gallery.runSettings(MANIFEST_ID).filter(r -> Boolean.TRUE.equals(r.sources().get(GutenbergCatalog.SOURCE)))
                .ifPresent(r -> refreshSoon(GutenbergCatalog.SOURCE));
        // one at a time: refreshSoon skips while another catalogue is fetching, so LibriVox waits a day
        gallery.runSettings(AUDIO_MANIFEST_ID).filter(r -> Boolean.TRUE.equals(r.sources().get(LibriVox.SOURCE)))
                .ifPresent(r -> refreshSoon(LibriVox.SOURCE));
    }

    /**
     * The whole LibriVox catalogue, a page at a time with a pause between pages; past the last page the API answers
     * 404. Kept only when it looks whole, as for Gutenberg.
     */
    void refreshLibriVox() {
        RunSettings run = gallery.runSettings(AUDIO_MANIFEST_ID).orElse(null);
        if (run == null) {
            return;
        }
        try {
            List<GutenbergCatalog.Row> rows = new ArrayList<>(25_000);
            for (int offset = 0; offset < 200 * LibriVox.PAGE; offset += LibriVox.PAGE) {
                byte[] body;
                try {
                    body = fetcher.get(allowed(run, LibriVox.pageUrl(offset)), 8 * 1024 * 1024);
                } catch (RuntimeException e) {
                    if (offset > 0 && String.valueOf(e.getMessage()).contains("answered 404")) {
                        break; // the end of the list
                    }
                    throw e;
                }
                List<LibriVox.Book> page = LibriVox.books(json, body);
                if (page.isEmpty()) {
                    break;
                }
                page.forEach(b -> rows.add(new GutenbergCatalog.Row(b.id(), b.title(), b.authors(), b.language(), "", null)));
                Thread.sleep(LIBRIVOX_PAUSE.toMillis());
            }
            if (rows.size() < 1000) {
                throw new IOException("The LibriVox catalogue had only " + rows.size() + " books; kept the old one");
            }
            replaceCatalogue(LibriVox.SOURCE, rows);
            log.info("LibriVox catalogue: {} audiobooks", rows.size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            log.warn("LibriVox catalogue fetch failed: {}", e.toString());
            String msg = GutenbergCatalog.cut(String.valueOf(e.getMessage()), 500);
            tx.executeWithoutResult(t -> jdbc.update("""
                    INSERT INTO tsundoku_pd_catalog (source, last_error, tried_at) VALUES (?, ?, ?)
                    ON DUPLICATE KEY UPDATE last_error = VALUES(last_error), tried_at = VALUES(tried_at)""",
                    LibriVox.SOURCE, msg, now()));
        }
    }

    void refreshGutenberg() {
        RunSettings run = gallery.runSettings(MANIFEST_ID).orElse(null);
        if (run == null) {
            return;
        }
        Path tmp = null;
        try {
            tmp = Files.createTempFile("tsundoku-gutenberg-", ".csv.gz");
            Files.delete(tmp);
            int status = fetcher.download(GutenbergCatalog.CATALOG_URL, hosts(run), MAX_CATALOG, Duration.ofMinutes(5), tmp);
            if (status != 200) {
                throw new IOException("Project Gutenberg answered " + status);
            }
            List<GutenbergCatalog.Row> rows = new ArrayList<>(80_000);
            try (InputStream in = Files.newInputStream(tmp)) {
                GutenbergCatalog.read(in, rows::add);
            }
            if (rows.size() < 1000) {
                throw new IOException("The catalogue had only " + rows.size() + " books; kept the old one");
            }
            replaceGutenberg(rows);
            log.info("Project Gutenberg catalogue: {} books", rows.size());
        } catch (IOException | RuntimeException e) {
            log.warn("Project Gutenberg catalogue fetch failed: {}", e.toString());
            String msg = GutenbergCatalog.cut(String.valueOf(e.getMessage()), 500);
            tx.executeWithoutResult(t -> jdbc.update("""
                    INSERT INTO tsundoku_pd_catalog (source, last_error, tried_at) VALUES (?, ?, ?)
                    ON DUPLICATE KEY UPDATE last_error = VALUES(last_error), tried_at = VALUES(tried_at)""",
                    GutenbergCatalog.SOURCE, msg, now()));
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                    Files.deleteIfExists(tmp.resolveSibling(tmp.getFileName() + ".part"));
                } catch (IOException ignored) {
                    // a temp file; the system cleans its folder
                }
            }
        }
    }

    /** Swaps Gutenberg's whole list in one transaction; public for the MariaDB test. */
    public void replaceGutenberg(List<GutenbergCatalog.Row> rows) {
        replaceCatalogue(GutenbergCatalog.SOURCE, rows);
    }

    /** Swaps one source's whole list in one transaction. */
    void replaceCatalogue(String source, List<GutenbergCatalog.Row> rows) {
        tx.executeWithoutResult(s -> {
            jdbc.update("DELETE FROM tsundoku_pd_title WHERE source = ?", source);
            jdbc.batchUpdate("""
                    INSERT INTO tsundoku_pd_title (source, source_id, title, authors, language, subjects, issued)
                    VALUES (?, ?, ?, ?, ?, ?, ?)""", rows, 2000, (ps, r) -> {
                ps.setString(1, source);
                ps.setString(2, r.id());
                ps.setString(3, r.title());
                ps.setString(4, r.authors());
                ps.setString(5, r.language());
                ps.setString(6, r.subjects());
                ps.setDate(7, r.issued() == null ? null : Date.valueOf(r.issued()));
            });
            jdbc.update("""
                    INSERT INTO tsundoku_pd_catalog (source, fetched_at, titles, last_error, tried_at) VALUES (?, ?, ?, NULL, ?)
                    ON DUPLICATE KEY UPDATE fetched_at = VALUES(fetched_at), titles = VALUES(titles), last_error = NULL,
                    tried_at = VALUES(tried_at)""", source, now(), rows.size(), now());
        });
    }

    // ---- adding a book

    /** Queues one book for the caller. No admin approval: the checks below are the gate. */
    public Download add(String source, String sourceId) {
        boolean audio = AUDIO_BUILT.contains(source);
        if (!BUILT.contains(source) && !audio) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Unknown source: " + source);
        }
        boolean se = StandardEbooks.SOURCE.equals(source);
        if (se ? StandardEbooks.slug(sourceId).isEmpty() : sourceId == null || !sourceId.matches("\\d{1,12}")) {
            throw ApiError.GENERIC_NOT_FOUND.createException("No such book");
        }
        RunSettings run = gallery.runSettings(audio ? AUDIO_MANIFEST_ID : MANIFEST_ID)
                .orElseThrow(() -> ApiError.GENERIC_BAD_REQUEST.createException(
                        (audio ? "Public domain audiobooks" : "Public domain ebooks") + " are not set up; ask an admin"));
        if (!Boolean.TRUE.equals(run.sources().get(source))) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("This source is switched off; ask an admin");
        }
        if (se && StandardEbooks.email(run.secrets()) == null) {
            throw ApiError.GENERIC_BAD_REQUEST.createException(
                    "Standard Ebooks downloads need a Patrons Circle e-mail on the integration's panel; open the book on Standard Ebooks instead");
        }
        long libraryId = library(run);
        BookLoreUser user = auth.getAuthenticatedUser();
        boolean admin = user.getPermissions() != null && user.getPermissions().isAdmin();
        Integer access = admin ? Integer.valueOf(1) : jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_library_mapping WHERE user_id = ? AND library_id = ?", Integer.class, user.getId(), libraryId);
        if (access == null || access == 0) {
            throw ApiError.FORBIDDEN.createException("You have no access to the library public domain books go to; ask an admin");
        }
        // Gutenberg and Standard Ebooks: from the stored catalogue (Standard Ebooks: what a search listed).
        // Wikisource: asked of Wikisource itself (outside any transaction).
        List<Map<String, Object>> t = Wikisource.SOURCE.equals(source)
                ? wikisourceTitle(run, sourceId)
                : jdbc.queryForList("SELECT title, authors FROM tsundoku_pd_title WHERE source = ? AND source_id = ?", source, sourceId);
        if (t.isEmpty()) {
            throw ApiError.GENERIC_NOT_FOUND.createException("No such book in the catalogue");
        }
        List<Download> existing = jdbc.query(DOWNLOAD_SQL + " WHERE source = ? AND source_id = ? AND state NOT IN ('FAILED', 'CANCELLED') ORDER BY id DESC LIMIT 1",
                this::download, source, sourceId);
        if (!existing.isEmpty()) {
            return existing.getFirst(); // already queued or in the library: once is enough
        }
        // each integration has its own daily limit; audiobooks are far bigger, so theirs defaults lower
        int perDay = number(run.values().get("downloads_per_day"), audio ? 10 : 50);
        List<String> group = audio ? AUDIO_BUILT : BUILT;
        Integer today = jdbc.queryForObject("SELECT COUNT(*) FROM tsundoku_pd_download WHERE state <> 'CANCELLED' AND created_at > ? AND source IN ("
                        + String.join(",", java.util.Collections.nCopies(group.size(), "?")) + ")", Integer.class,
                java.util.stream.Stream.concat(java.util.stream.Stream.of(Timestamp.from(clock.instant().minus(Duration.ofDays(1)))),
                        group.stream()).toArray());
        if (today != null && today >= perDay) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Today's limit of " + perDay + " books is reached; try again tomorrow");
        }
        long estimate = audio ? audiobookSize(run, sourceId) : SIZE_ESTIMATE;
        requireRoom(folder(libraryId), number(run.values().get("free_space_reserve_gb"), 2), estimate);
        Timestamp now = now();
        Long id = tx.execute(s -> {
            jdbc.update("""
                    INSERT INTO tsundoku_pd_download (source, source_id, title, authors, library_id, requested_by, state, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, 'QUEUED', ?, ?)""", source, sourceId, t.getFirst().get("title"),
                    t.getFirst().get("authors"), libraryId, user.getId(), now, now);
            return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        });
        worker.execute(this::drain);
        return jdbc.query(DOWNLOAD_SQL + " WHERE id = ?", this::download, id).getFirst();
    }

    /** LibriVox's running time at the chosen quality; asked of LibriVox, outside any transaction. */
    private long audiobookSize(RunSettings run, String id) {
        byte[] body = fetcher.get(allowed(run, LibriVox.bookUrl(id)), 256 * 1024);
        long seconds = LibriVox.seconds(json, body);
        return Math.max(SIZE_ESTIMATE, seconds * LibriVox.bytesPerSecond(quality(run)));
    }

    private static String quality(RunSettings run) {
        return "128kb".equals(run.values().get("quality")) ? "128kb" : "64kb";
    }

    private List<Map<String, Object>> wikisourceTitle(RunSettings run, String pageId) {
        byte[] body = fetcher.get(allowed(run, Wikisource.pageUrl(pageId)), 256 * 1024);
        return Wikisource.title(json, body).map(title -> List.<Map<String, Object>>of(Map.of("title", title, "authors", "")))
                .orElse(List.of());
    }

    public List<Download> downloads() {
        BookLoreUser user = auth.getAuthenticatedUser();
        boolean admin = user.getPermissions() != null && user.getPermissions().isAdmin();
        return admin
                ? jdbc.query(DOWNLOAD_SQL + " ORDER BY id DESC LIMIT 100", this::download)
                : jdbc.query(DOWNLOAD_SQL + " WHERE requested_by = ? ORDER BY id DESC LIMIT 100", this::download, user.getId());
    }

    static void requireRoom(Path folder, int reserveGb) {
        requireRoom(folder, reserveGb, SIZE_ESTIMATE);
    }

    static void requireRoom(Path folder, int reserveGb, long needed) {
        long usable;
        try {
            FileStore store = Files.getFileStore(existingParent(folder));
            usable = store.getUsableSpace();
        } catch (IOException e) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Cannot check the library's free space; ask an admin");
        }
        if (usable - needed < (long) reserveGb * GIB) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The library's disk is nearly full; ask an admin");
        }
    }

    private static Path existingParent(Path p) {
        Path cur = p.toAbsolutePath();
        while (cur != null && !Files.exists(cur)) {
            cur = cur.getParent();
        }
        return cur == null ? p : cur;
    }

    // ---- the worker

    /** Runs on the single worker thread: one download at a time, oldest first. */
    void drain() {
        while (!Thread.currentThread().isInterrupted()) {
            // a failure here (database briefly gone) leaves the rows QUEUED for the next add or restart
            List<Map<String, Object>> next = jdbc.queryForList(
                    "SELECT id, source, source_id, title, authors, library_id FROM tsundoku_pd_download WHERE state = 'QUEUED' ORDER BY id LIMIT 1");
            if (next.isEmpty()) {
                return;
            }
            Map<String, Object> d = next.getFirst();
            long id = ((Number) d.get("id")).longValue();
            // Jarod 12-10 (hl-67n.106.1.24): switching the integration off or removing it cancels what still waits
            if (gallery.runSettings(AUDIO_BUILT.contains(String.valueOf(d.get("source"))) ? AUDIO_MANIFEST_ID : MANIFEST_ID).isEmpty()) {
                setState(id, State.CANCELLED, "Its integration was switched off or removed before it started.", null);
                continue;
            }
            setState(id, State.DOWNLOADING, null, null);
            try {
                Path file = fetch(String.valueOf(d.get("source")), String.valueOf(d.get("source_id")), String.valueOf(d.get("title")),
                        String.valueOf(d.get("authors")), ((Number) d.get("library_id")).longValue());
                setState(id, State.DONE, null, file.toString());
                // an audiobook of several sections is a folder, imported as one book
                importer.processEvent(StandardWatchEventKinds.ENTRY_CREATE, ((Number) d.get("library_id")).longValue(), file,
                        Files.isDirectory(file));
            } catch (IOException | RuntimeException e) {
                log.warn("Public domain download {} failed: {}", id, e.toString());
                setState(id, State.FAILED, GutenbergCatalog.cut(String.valueOf(e.getMessage()), 500), null);
            }
        }
    }

    private Path fetch(String source, String sourceId, String title, String authors, long libraryId) throws IOException {
        if (LibriVox.SOURCE.equals(source)) {
            return fetchAudiobook(sourceId, title, authors, libraryId);
        }
        RunSettings run = gallery.runSettings(MANIFEST_ID)
                .orElseThrow(() -> new IOException("Public domain ebooks were removed or switched off"));
        boolean ws = Wikisource.SOURCE.equals(source);
        boolean se = StandardEbooks.SOURCE.equals(source);
        String name = ws ? "Wikisource" : se ? "Standard Ebooks" : "Project Gutenberg";
        String email = se ? StandardEbooks.email(run.secrets()) : null;
        String slug = se ? StandardEbooks.slug(sourceId).orElseThrow(() -> new IOException("Not a Standard Ebooks book: " + sourceId)) : null;
        if (se && email == null) {
            throw new IOException("The Standard Ebooks Patrons Circle e-mail was removed; add it on the integration's panel and try again");
        }
        Path dir = folder(libraryId).resolve(name);
        Files.createDirectories(dir);
        Path target = dir.resolve(fileName(authors, title, ws ? "ws" + sourceId : se ? "se-" + shortHash(slug) : "pg" + sourceId));
        if (Files.exists(target)) {
            return target; // a copy from earlier is already there; import it again
        }
        Set<String> hosts = hosts(run);
        int status;
        if (se) {
            status = fetcher.download(StandardEbooks.epubUrl(slug), hosts, MAX_FILE, Duration.ofMinutes(5), target,
                    StandardEbooks.headers(email, false));
            if (status == 401 || status == 403) {
                throw new IOException("Standard Ebooks did not accept the Patrons Circle e-mail (" + status + ")");
            }
        } else if (ws) {
            // the export tool builds the EPUB on request: a long work can take a while
            status = fetcher.download(Wikisource.epubUrl(title), hosts, MAX_FILE, Duration.ofMinutes(10), target);
        } else {
            status = fetcher.download(GutenbergCatalog.epubUrl(sourceId), hosts, MAX_FILE, Duration.ofMinutes(5), target);
            if (status == 503 || status == 404) {
                // Gutenberg's CDN refuses some big files ("response object too large"); the plain EPUB is smaller
                status = fetcher.download(GutenbergCatalog.plainEpubUrl(sourceId), hosts, MAX_FILE, Duration.ofMinutes(5), target);
            }
        }
        if (status != 200) {
            throw new IOException(name + " answered " + status + "; try again later");
        }
        try (InputStream in = Files.newInputStream(target)) {
            byte[] magic = in.readNBytes(2);
            if (magic.length < 2 || magic[0] != 'P' || magic[1] != 'K') {
                Files.delete(target);
                throw new IOException(name + " sent something that is not an EPUB");
            }
        }
        return target;
    }

    /**
     * A LibriVox book from its Internet Archive copy (hl-67n.105.5): the sections' MP3s in the chosen quality, into a
     * hidden ".part" folder first, renamed into place once all are there, so a half book is never imported. One
     * section is a single file instead: Grimmory takes a folder as one audiobook only from two files up.
     */
    private Path fetchAudiobook(String sourceId, String title, String authors, long libraryId) throws IOException {
        RunSettings run = gallery.runSettings(AUDIO_MANIFEST_ID)
                .orElseThrow(() -> new IOException("Public domain audiobooks were removed or switched off"));
        Set<String> hosts = hosts(run);
        if (!hosts.contains("archive.org")) {
            throw new IOException("The integration does not declare archive.org, where LibriVox keeps its files");
        }
        byte[] book = fetcher.get(allowed(run, LibriVox.bookUrl(sourceId)), 256 * 1024);
        String item = LibriVox.identifier(json, book)
                .orElseThrow(() -> new IOException("LibriVox lists no Internet Archive copy of this book"));
        byte[] meta = fetcher.get(allowed(run, LibriVox.metadataUrl(item)), 16 * 1024 * 1024);
        String server = LibriVox.server(json, meta).orElseThrow(() -> new IOException("The Internet Archive named no file server"));
        String dir = LibriVox.dir(json, meta);
        if (dir.isEmpty()) {
            throw new IOException("The Internet Archive named no folder for " + item);
        }
        String quality = quality(run);
        List<LibriVox.Track> tracks = LibriVox.tracks(json, meta, quality);
        if (tracks.isEmpty()) {
            throw new IOException("The Internet Archive copy has no " + quality + " MP3s");
        }
        // the item's own file server: archive.org redirects there, and the fetcher follows no redirects
        Set<String> fileHosts = new HashSet<>(hosts);
        fileHosts.add(server);
        Path base = folder(libraryId).resolve("LibriVox");
        Files.createDirectories(base);
        requireRoom(base, number(run.values().get("free_space_reserve_gb"), 2), tracks.stream().mapToLong(LibriVox.Track::size).sum());
        String stem = fileStem(authors, title, "lv" + sourceId);
        if (tracks.size() == 1) {
            Path target = base.resolve(stem + ".mp3");
            if (!Files.exists(target)) {
                track(server, dir, tracks.getFirst(), fileHosts, target);
            }
            return target;
        }
        Path done = base.resolve(stem);
        if (Files.exists(done)) {
            return done; // a copy from earlier is already there; import it again
        }
        Path part = base.resolve("." + stem + ".part");
        deleteTree(part);
        Files.createDirectories(part);
        try {
            for (int i = 0; i < tracks.size(); i++) {
                LibriVox.Track t = tracks.get(i);
                track(server, dir, t, fileHosts, part.resolve(String.format(Locale.ROOT, "%03d %s", i + 1, t.name())));
            }
            Files.move(part, done, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            deleteTree(part);
            throw e;
        }
        return done;
    }

    private void track(String server, String dir, LibriVox.Track t, Set<String> hosts, Path target) throws IOException {
        String url = "https://" + server + dir + "/"
                + java.net.URLEncoder.encode(t.name(), java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
        int status = fetcher.download(url, hosts, MAX_TRACK, Duration.ofMinutes(10), target);
        if (status != 200) {
            throw new IOException("The Internet Archive answered " + status + " for a section; try again later");
        }
        try (InputStream in = Files.newInputStream(target)) {
            if (!isMp3(in.readNBytes(3))) {
                Files.delete(target);
                throw new IOException("The Internet Archive sent something that is not an MP3");
            }
        }
    }

    /** An ID3 tag, or an MPEG audio frame's sync bits. */
    static boolean isMp3(byte[] head) {
        if (head.length >= 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
            return true;
        }
        return head.length >= 2 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    /** Eight hex digits of the slug's SHA-256: a short, stable file-name tag for a Standard Ebooks book. */
    static String shortHash(String slug) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(slug.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(d, 0, 4);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** "Jane Austen - Pride and Prejudice (pg1342).epub", or "The Raven (Poe) (ws12345).epub"; safe on every file system. */
    static String fileName(String authors, String title, String tag) {
        return fileStem(authors, title, tag) + ".epub";
    }

    /** The name without its extension: "Jane Austen - Pride and Prejudice (lv253)". */
    static String fileStem(String authors, String title, String tag) {
        String a = authors == null || authors.isBlank() ? "" : authors.split(",")[0].strip() + " - ";
        String base = (a + title).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\.{2,}", " ").replaceAll("\\s+", " ").strip();
        base = base.replaceAll("^[.\\s]+|[.\\s]+$", "");
        if (base.isEmpty()) {
            base = "Untitled";
        }
        if (base.length() > 150) {
            base = base.substring(0, 150).strip();
        }
        return base + " (" + tag + ")";
    }

    Path folder(long libraryId) {
        List<String> paths = jdbc.queryForList("SELECT path FROM library_path WHERE library_id = ? ORDER BY id LIMIT 1",
                String.class, libraryId);
        if (paths.isEmpty()) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("The chosen library has no folder; ask an admin");
        }
        return Path.of(paths.getFirst());
    }

    private static long library(RunSettings run) {
        Object v = run.values().get("library");
        if (!(v instanceof Number n) || n.longValue() <= 0) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("No library is chosen for public domain books; ask an admin");
        }
        return n.longValue();
    }

    static Set<String> hosts(RunSettings run) {
        Set<String> h = new HashSet<>();
        for (String c : run.manifest().contacts() == null ? List.<String>of() : run.manifest().contacts()) {
            h.add(c.toLowerCase(Locale.ROOT));
        }
        return h;
    }

    private static int number(Object v, int fallback) {
        return v instanceof Number n ? n.intValue() : fallback;
    }

    private void setState(long id, State state, String message, String file) {
        // in a transaction: the pool runs with auto-commit off, so a bare update is rolled back (see TsundokuState)
        tx.executeWithoutResult(t -> jdbc.update(
                "UPDATE tsundoku_pd_download SET state = ?, message = ?, file_path = COALESCE(?, file_path), updated_at = ? WHERE id = ?",
                state.name(), message, file, now(), id));
    }

    private static final String DOWNLOAD_SQL =
            "SELECT id, source, source_id, title, authors, state, message, created_at, updated_at FROM tsundoku_pd_download";

    private Download download(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Download(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7), instant(rs.getTimestamp(8)), instant(rs.getTimestamp(9)));
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
