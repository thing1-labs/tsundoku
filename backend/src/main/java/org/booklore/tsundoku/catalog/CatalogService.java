package org.booklore.tsundoku.catalog;

import org.booklore.tsundoku.catalog.Catalog.*;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * The catalogue as the rest of Tsundoku sees it: Hardcover behind a database cache.
 * Search answers keep for a day, authors and series for a week, books and editions for a month.
 */
@Service
public class CatalogService {

    /** v2: works carry their languages (hl-67n.25); older entries would show every translation. */
    static final String AUTHOR_KEY = "hc:author:v2:";
    static final Duration SEARCH_TTL = Duration.ofDays(1);
    static final Duration AUTHOR_TTL = Duration.ofDays(7);
    static final Duration SERIES_TTL = Duration.ofDays(7);
    static final Duration BOOK_TTL = Duration.ofDays(30);

    public record Status(String provider, boolean configured, Long dailyRemaining, Instant dailyResetAt) {
    }

    /** Wrapper so a list of authors can be cached as one record. */
    public record AuthorHits(List<Author> authors) {
    }

    /** Wrapper so a list of series can be cached as one record. */
    public record SeriesHits(List<Series> series) {
    }

    private final HardcoverCatalogClient hardcover;
    private final ComicVineCatalogClient comicVine;
    private final CatalogCache cache;

    public CatalogService(HardcoverCatalogClient hardcover, ComicVineCatalogClient comicVine, CatalogCache cache) {
        this.hardcover = hardcover;
        this.comicVine = comicVine;
        this.cache = cache;
    }

    /** ComicVine has a key, so comics Hardcover doesn't list can be looked up there (hl-67n.60). */
    public boolean comicsConfigured() {
        return comicVine.isConfigured();
    }

    /** ComicVine volumes of that name; empty when ComicVine isn't set up (hl-67n.60). */
    public List<Series> searchComicSeries(String name) {
        if (!comicVine.isConfigured()) {
            return List.of();
        }
        String q = normalizeQuery(name);
        return cache.get("cv:series-search:" + q, SERIES_TTL, SeriesHits.class,
                () -> Optional.of(new SeriesHits(comicVine.searchVolumes(q, 10)))).orElseThrow().value().series();
    }

    public Status status() {
        HardcoverRateLimit.Snapshot q = hardcover.quota();
        return new Status("hardcover", hardcover.isConfigured(), q.dailyRemaining(), q.dailyResetAt());
    }

    /** Authors, series and books matching free text, in one answer. */
    public Cached<SearchResults> search(String query) {
        String q = normalizeQuery(query);
        return cache.get("hc:search:" + q, SEARCH_TTL, SearchResults.class, () -> Optional.of(new SearchResults(
                hardcover.searchAuthors(q, 6), hardcover.searchSeries(q, 6), hardcover.searchBooks(q, 15)))).orElseThrow();
    }

    public Cached<AuthorHits> searchAuthors(String name) {
        String q = normalizeQuery(name);
        return cache.get("hc:authors:" + q, AUTHOR_TTL, AuthorHits.class,
                () -> Optional.of(new AuthorHits(hardcover.searchAuthors(q, 10)))).orElseThrow();
    }

    public Cached<SeriesHits> searchSeries(String name) {
        String q = normalizeQuery(name);
        return cache.get("hc:series-search:" + q, SERIES_TTL, SeriesHits.class,
                () -> Optional.of(new SeriesHits(hardcover.searchSeries(q, 10)))).orElseThrow();
    }

    public Optional<Cached<AuthorDetail>> author(String catalogId) {
        OptionalLong id = HardcoverMapper.parseId(catalogId);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        return cache.get(AUTHOR_KEY + id.getAsLong(), AUTHOR_TTL, AuthorDetail.class, () -> hardcover.author(id.getAsLong()));
    }

    /** One author's profile (bio, photo) without their works. */
    public Optional<Cached<Author>> authorProfile(String catalogId) {
        OptionalLong id = HardcoverMapper.parseId(catalogId);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        return cache.get("hc:author-profile:" + id.getAsLong(), AUTHOR_TTL, Author.class,
                () -> hardcover.authors(List.of(id.getAsLong())).stream().findFirst());
    }

    /** Several authors' profiles, uncached (bulk author info fetch), keyed by catalogue id. */
    public Map<String, Author> authorProfiles(Collection<String> catalogIds) {
        List<Long> ids = catalogIds.stream().map(HardcoverMapper::parseId).filter(OptionalLong::isPresent)
                .map(OptionalLong::getAsLong).distinct().toList();
        Map<String, Author> out = new HashMap<>();
        for (int i = 0; i < ids.size(); i += HardcoverCatalogClient.MAX_IDS) {
            hardcover.authors(ids.subList(i, Math.min(ids.size(), i + HardcoverCatalogClient.MAX_IDS))).forEach(a -> out.put(a.id(), a));
        }
        return out;
    }

    public Optional<Cached<SeriesDetail>> series(String catalogId) {
        OptionalLong volume = ComicVineMapper.volumeId(catalogId);
        if (volume.isPresent()) {
            return cache.get("cv:series:" + volume.getAsLong(), SERIES_TTL, SeriesDetail.class,
                    () -> comicVine.volume(volume.getAsLong()));
        }
        OptionalLong id = HardcoverMapper.parseId(catalogId);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        return cache.get("hc:series:" + id.getAsLong(), SERIES_TTL, SeriesDetail.class, () -> hardcover.series(id.getAsLong()));
    }

    /** A series as last fetched, without a provider call: for pages that list many series (hl-67n.37). */
    public Optional<SeriesDetail> cachedSeries(String catalogId) {
        OptionalLong volume = ComicVineMapper.volumeId(catalogId);
        if (volume.isPresent()) {
            return cache.peek("cv:series:" + volume.getAsLong(), SeriesDetail.class);
        }
        OptionalLong id = HardcoverMapper.parseId(catalogId);
        return id.isEmpty() ? Optional.empty() : cache.peek("hc:series:" + id.getAsLong(), SeriesDetail.class);
    }

    public Optional<Cached<BookDetail>> book(String catalogId) {
        OptionalLong id = HardcoverMapper.parseId(catalogId);
        if (id.isEmpty()) {
            return Optional.empty();
        }
        long n = id.getAsLong();
        return cache.get("hc:book:" + n, BOOK_TTL, BookDetail.class, () -> hardcover.books(List.of(n)).stream().findFirst()
                .map(b -> new BookDetail(b, hardcover.editions(n))));
    }

    /** Uncached lookup of several books by Hardcover id (used to place library books), in chunks. */
    public List<Book> booksByHardcoverIds(List<Long> ids) {
        int max = HardcoverCatalogClient.MAX_IDS;
        if (ids.size() <= max) {
            return hardcover.books(ids);
        }
        List<Book> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += max) {
            out.addAll(hardcover.books(ids.subList(i, Math.min(ids.size(), i + max))));
        }
        return out;
    }

    /** A user's Hardcover Want to Read shelf (their own key, not cached). */
    public List<Book> wantToRead(String userKey) {
        return hardcover.wantToRead(userKey, 500);
    }

    static String normalizeQuery(String q) {
        if (q == null) {
            return "";
        }
        String n = q.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        return n.length() > 120 ? n.substring(0, 120) : n;
    }
}
