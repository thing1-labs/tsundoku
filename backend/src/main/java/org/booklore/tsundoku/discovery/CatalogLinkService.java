package org.booklore.tsundoku.discovery;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.booklore.exception.ApiError;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.repository.AuthorRepository;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.booklore.tsundoku.discovery.CatalogLinkEntity.Kind;
import org.booklore.tsundoku.editions.EditionMatcher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Finds and remembers which catalogue author or series a library author or series is.
 *
 * <p>Order of evidence: a link someone chose by hand; the Hardcover ids already on our books
 * (from a metadata fetch); then a name search, picked by {@link LinkPicker}. "Nothing found" is
 * remembered for a week, so a page view doesn't search again every time.
 */
@Slf4j
@Service
public class CatalogLinkService {

    static final Duration RETRY_NOT_FOUND = Duration.ofDays(7);
    private static final int MAX_ID_LOOKUP = 10;

    public record Resolution(String catalogId, String catalogName, boolean chosenByUser) {
        public boolean found() {
            return catalogId != null;
        }
    }

    @PersistenceContext
    private EntityManager em;

    private final CatalogLinkRepository links;
    private final AuthorRepository authors;
    private final CatalogService catalog;

    public CatalogLinkService(CatalogLinkRepository links, AuthorRepository authors, CatalogService catalog) {
        this.links = links;
        this.authors = authors;
        this.catalog = catalog;
    }

    // ---- authors -------------------------------------------------------------------------------

    // Not @Transactional on purpose: this calls the catalogue, which can wait on the rate limit or
    // the network for many seconds. A transaction would hold one of the few database connections
    // for all that time. Each read and the final save use their own short transaction.
    public Resolution author(long localAuthorId) {
        AuthorEntity author = authors.findById(localAuthorId).orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Author not found: " + localAuthorId));
        Optional<Resolution> known = remembered(Kind.AUTHOR, String.valueOf(localAuthorId));
        if (known.isPresent()) {
            return known.get();
        }
        List<Object[]> books = em.createQuery("SELECT m.title, m.hardcoverBookId FROM BookMetadataEntity m JOIN m.authors a"
                + " WHERE a.id = :id", Object[].class).setParameter("id", localAuthorId).getResultList();

        Optional<Catalog.AuthorRef> byIds = authorFromHardcoverIds(author.getName(), hardcoverIds(books, 1));
        if (byIds.isPresent()) {
            return save(Kind.AUTHOR, String.valueOf(localAuthorId), byIds.get().id(), byIds.get().name(), false);
        }
        List<String> titles = books.stream().map(r -> (String) r[0]).filter(Objects::nonNull).toList();
        Optional<Catalog.Author> picked = LinkPicker.author(author.getName(), titles,
                catalog.searchAuthors(author.getName()).value().authors());
        return save(Kind.AUTHOR, String.valueOf(localAuthorId), picked.map(Catalog.Author::id).orElse(null),
                picked.map(Catalog.Author::name).orElse(null), false);
    }

    /** Hardcover authors with this library author's name, for "Not the right author?". */
    public List<Catalog.Author> authorCandidates(long localAuthorId) {
        AuthorEntity author = authors.findById(localAuthorId).orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Author not found: " + localAuthorId));
        return catalog.searchAuthors(author.getName()).value().authors();
    }

    @Transactional
    public Resolution chooseAuthor(long localAuthorId, String catalogId, String catalogName) {
        authors.findById(localAuthorId).orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("Author not found: " + localAuthorId));
        requireCatalogId(catalogId);
        return save(Kind.AUTHOR, String.valueOf(localAuthorId), catalogId, catalogName, true);
    }

    /** Library author ids for catalogue author ids that are linked (for "in your library" on search). */
    @Transactional(readOnly = true)
    public Map<String, Long> localAuthorsFor(List<String> catalogAuthorIds) {
        if (catalogAuthorIds.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> out = new HashMap<>();
        for (CatalogLinkEntity l : links.findByKindAndCatalogIdIn(Kind.AUTHOR, catalogAuthorIds)) {
            out.putIfAbsent(l.getCatalogId(), Long.valueOf(l.getLocalKey()));
        }
        return out;
    }

    // ---- series --------------------------------------------------------------------------------

    // Not @Transactional on purpose: this calls the catalogue, which can wait on the rate limit or
    // the network for many seconds. A transaction would hold one of the few database connections
    // for all that time. Each read and the final save use their own short transaction.
    //
    // A library series is only answered for someone who can see one of its books (hl-67n.24):
    // the name alone would otherwise tell any user whether a series exists in a library they
    // are not assigned to. {@code libraries} is LocalLibrary.visibleLibraries (empty = admin, all).
    public Resolution series(String seriesName, Optional<Set<Long>> libraries) {
        String key = EditionMatcher.normalize(seriesName);
        if (key.isEmpty()) {
            return new Resolution(null, null, false);
        }
        if (libraries.isPresent() && libraries.get().isEmpty()) {
            throw seriesNotFound();
        }
        String scope = SERIES_BOOKS + (libraries.isPresent() ? " AND b.library.id IN :libs" : "");
        var booksQuery = em.createQuery("SELECT m.title, m.hardcoverBookId FROM BookMetadataEntity m JOIN m.book b" + scope, Object[].class)
                .setParameter("name", seriesName.trim());
        libraries.ifPresent(ids -> booksQuery.setParameter("libs", ids));
        List<Object[]> books = booksQuery.getResultList();
        if (books.isEmpty()) {
            throw seriesNotFound();
        }
        Optional<Resolution> known = remembered(Kind.SERIES, key);
        if (known.isPresent()) {
            return known.get();
        }
        Optional<Catalog.SeriesRef> byIds = seriesFromHardcoverIds(seriesName, hardcoverIds(books, 1));
        if (byIds.isPresent()) {
            return save(Kind.SERIES, key, byIds.get().id(), byIds.get().name(), false);
        }
        var authorsQuery = em.createQuery("SELECT DISTINCT a.name FROM BookMetadataEntity m JOIN m.book b JOIN m.authors a" + scope, String.class)
                .setParameter("name", seriesName.trim());
        libraries.ifPresent(ids -> authorsQuery.setParameter("libs", ids));
        Set<String> seriesAuthors = new LinkedHashSet<>(authorsQuery.getResultList());
        List<Catalog.Series> candidates = catalog.searchSeries(seriesName).value().series();
        Optional<Catalog.Series> picked = LinkPicker.series(seriesName, seriesAuthors, candidates);
        if (picked.isEmpty() && !seriesAuthors.isEmpty()) {
            // "Cradle" alone ranks other Cradles first; try again with the author's name. Without a
            // leading article: "The Laundry Files Charles Stross" finds only stray "The Laundry
            // Files #5" records, "Laundry Files Charles Stross" finds the series (hl-67n.48).
            String bare = seriesName.trim().replaceFirst("(?i)^(the|a|an)\\s+", "");
            candidates = catalog.searchSeries(bare + " " + seriesAuthors.iterator().next()).value().series();
            picked = LinkPicker.series(seriesName, seriesAuthors, candidates);
        }
        return save(Kind.SERIES, key, picked.map(Catalog.Series::id).orElse(null), picked.map(Catalog.Series::name).orElse(null), false);
    }

    @Transactional
    public Resolution chooseSeries(String seriesName, String catalogId, String catalogName) {
        String key = EditionMatcher.normalize(seriesName);
        if (key.isEmpty()) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Series name is empty");
        }
        requireCatalogId(catalogId);
        return save(Kind.SERIES, key, catalogId, catalogName, true);
    }

    // ---- helpers -------------------------------------------------------------------------------

    /**
     * Every series name in the libraries, the one with most books first (hl-67n.48). One spelling
     * per series, compared as {@link #series} compares names.
     */
    public List<String> seriesNamesByBookCount() {
        return em.createQuery("SELECT MIN(m.seriesName) FROM BookMetadataEntity m JOIN m.book b"
                        + " WHERE m.seriesName IS NOT NULL AND TRIM(m.seriesName) <> '' AND (b.deleted IS NULL OR b.deleted = false)"
                        + " GROUP BY LOWER(m.seriesName) ORDER BY COUNT(b) DESC, MIN(m.seriesName)", String.class)
                .getResultList();
    }

    /** What is already known about a series' link, without asking the catalogue (hl-67n.48). */
    public Optional<Resolution> knownSeries(String seriesName) {
        String key = EditionMatcher.normalize(seriesName);
        return key.isEmpty() ? Optional.empty() : remembered(Kind.SERIES, key);
    }

    private static final String SERIES_BOOKS = " WHERE LOWER(m.seriesName) = LOWER(:name) AND (b.deleted IS NULL OR b.deleted = false)";

    private static RuntimeException seriesNotFound() {
        return ApiError.GENERIC_NOT_FOUND.createException("Series not found");
    }

    private Optional<Resolution> remembered(Kind kind, String key) {
        return links.findById(new CatalogLinkEntity.Key(kind, key))
                .filter(l -> l.getCatalogId() != null || l.getLinkedAt().plus(RETRY_NOT_FOUND).isAfter(Instant.now()))
                .map(l -> new Resolution(l.getCatalogId(), l.getCatalogName(), l.isChosenByUser()));
    }

    private Resolution save(Kind kind, String key, String catalogId, String name, boolean chosen) {
        links.save(CatalogLinkEntity.builder().kind(kind).localKey(key).catalogId(catalogId)
                .catalogName(name == null ? null : name.substring(0, Math.min(255, name.length())))
                .chosenByUser(chosen).linkedAt(Instant.now()).build());
        return new Resolution(catalogId, name, chosen);
    }

    private static List<Long> hardcoverIds(List<Object[]> rows, int column) {
        return rows.stream().map(r -> (String) r[column]).filter(Objects::nonNull)
                .map(String::trim).filter(s -> s.matches("\\d{1,12}")).map(Long::valueOf)
                .distinct().limit(MAX_ID_LOOKUP).toList();
    }

    /** The author credited on most of our Hardcover-identified books, if their name matches. */
    private Optional<Catalog.AuthorRef> authorFromHardcoverIds(String localName, List<Long> ids) {
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        String key = LinkPicker.personKey(localName);
        return catalog.booksByHardcoverIds(ids).stream()
                .flatMap(b -> b.authors().stream())
                .filter(a -> a.id() != null && LinkPicker.personKey(a.name()).equals(key))
                .collect(Collectors.groupingBy(a -> a, Collectors.counting()))
                .entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey);
    }

    private Optional<Catalog.SeriesRef> seriesFromHardcoverIds(String localName, List<Long> ids) {
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        String key = EditionMatcher.normalize(localName);
        return catalog.booksByHardcoverIds(ids).stream()
                .flatMap(b -> b.series().stream())
                .filter(s -> EditionMatcher.normalize(s.name()).equals(key))
                .map(s -> new Catalog.SeriesRef(s.id(), s.name(), null))
                .collect(Collectors.groupingBy(s -> s, Collectors.counting()))
                .entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey);
    }

    private static void requireCatalogId(String catalogId) {
        if (HardcoverMapper.parseId(catalogId).isEmpty()) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Unknown catalogue id");
        }
    }
}
