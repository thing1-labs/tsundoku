package org.booklore.tsundoku.matching;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.repository.BookMetadataRepository;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.HardcoverCatalogClient;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Tsundoku "Fix Match" (like Plex's): tie a library book to the catalogue book the user picked.
 *
 * <p>Sets and locks the Hardcover ids, so later fetches use that book, takes its title, and
 * deals with identifiers that belong to a different book. An ISBN none of the picked book's
 * editions has is replaced by the picked book's own, never left empty (Jarod, hl-67n.24, 11-18):
 * with no replacement, or when the edition list was cut off and may simply not reach it, the
 * ISBN stays. An ASIN none of its editions has is cleared, and so is the Goodreads id, which we
 * can't check. The caller then runs a metadata fetch that replaces everything the match has a
 * value for.
 *
 * <p>The catalogue lookup runs before the transaction, not inside it: it can wait on Hardcover's
 * rate limit for many seconds, and the pool has only 5 connections (hl-67n.24).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookMatchService {

    private final BookMetadataRepository metadataRepository;
    private final CatalogService catalog;
    private final TransactionTemplate tx;
    private final LocalLibrary localLibrary;

    public record MatchResult(long bookId, String hardcoverBookId, String hardcoverSlug, String title,
                              List<String> cleared, List<String> replaced) {
    }

    public MatchResult match(long bookId, String catalogId) {
        if (catalogId == null || !catalogId.startsWith("hardcover:")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a Hardcover book id");
        }
        // A missing book is answered before spending a Hardcover request on it.
        if (!metadataRepository.existsById(bookId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Book not found");
        }
        Catalog.BookDetail detail = catalog.book(catalogId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Catalogue book not found"))
                .value();
        if (detail == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Catalogue unavailable");
        }
        return tx.execute(status -> apply(bookId, catalogId, detail));
    }

    private MatchResult apply(long bookId, String catalogId, Catalog.BookDetail detail) {
        BookMetadataEntity m = metadataRepository.findById(bookId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Book not found"));
        String hcId = catalogId.substring("hardcover:".length());
        String slug = slug(detail.book().url());

        Set<String> isbns = new HashSet<>();
        Set<String> asins = new HashSet<>();
        // The book's own ISBNs (its default editions) come first, so they are the replacements.
        List<String> ownIsbns = new ArrayList<>(detail.book().isbns());
        for (Catalog.Edition e : detail.editions()) {
            if (e.isbn13() != null) ownIsbns.add(e.isbn13());
            if (e.isbn10() != null) ownIsbns.add(e.isbn10());
            if (e.asin() != null) asins.add(clean(e.asin()));
        }
        for (String i : ownIsbns) {
            isbns.add(clean(i));
        }
        boolean editionsComplete = detail.editions().size() < HardcoverCatalogClient.EDITION_LIMIT;

        List<String> cleared = new ArrayList<>();
        List<String> replaced = new ArrayList<>();
        if (editionsComplete) {
            replaceIfForeign("isbn13", m.getIsbn13(), m.getIsbn13Locked(), isbns,
                    firstOfLength(ownIsbns, 13), m::setIsbn13, replaced);
            replaceIfForeign("isbn10", m.getIsbn10(), m.getIsbn10Locked(), isbns,
                    firstOfLength(ownIsbns, 10), m::setIsbn10, replaced);
        }
        clearIfForeign("asin", m.getAsin(), m.getAsinLocked(), asins, () -> m.setAsin(null), cleared);
        if (notBlank(m.getGoodreadsId()) && !Boolean.TRUE.equals(m.getGoodreadsIdLocked())) {
            m.setGoodreadsId(null);
            cleared.add("goodreadsId");
        }

        // The picked book's title goes in now, so the fetch that follows searches the other
        // providers for the right book; the fetch then brings the rest (cover, series, ...).
        if (notBlank(detail.book().title()) && !Boolean.TRUE.equals(m.getTitleLocked())) {
            m.setTitle(detail.book().title());
        }
        m.setHardcoverBookId(hcId);
        m.setHardcoverBookIdLocked(true);
        if (slug != null) {
            m.setHardcoverId(slug);
            m.setHardcoverIdLocked(true);
        }
        metadataRepository.save(m);
        localLibrary.invalidate(); // the Hardcover id decides ownership; show the new match at once
        log.info("Fix Match: book {} → Hardcover {} '{}' (cleared {}, replaced {})",
                bookId, hcId, detail.book().title(), cleared, replaced);
        return new MatchResult(bookId, hcId, slug, detail.book().title(), cleared, replaced);
    }

    static void clearIfForeign(String field, String value, Boolean locked, Set<String> known,
                               Runnable clear, List<String> cleared) {
        if (!notBlank(value) || Boolean.TRUE.equals(locked) || known.contains(clean(value))) {
            return;
        }
        clear.run();
        cleared.add(field);
    }

    /** Replaces a foreign value with the picked book's; with nothing to replace it by, keeps it. */
    static void replaceIfForeign(String field, String value, Boolean locked, Set<String> known,
                                 String replacement, Consumer<String> set, List<String> replaced) {
        if (replacement == null || !notBlank(value) || Boolean.TRUE.equals(locked) || known.contains(clean(value))) {
            return;
        }
        set.accept(replacement);
        replaced.add(field);
    }

    static String firstOfLength(List<String> isbns, int length) {
        for (String i : isbns) {
            String c = clean(i);
            if (c.length() == length) {
                return c;
            }
        }
        return null;
    }

    static String slug(String url) {
        if (url == null) {
            return null;
        }
        int i = url.lastIndexOf('/');
        String s = i >= 0 ? url.substring(i + 1) : url;
        return s.isBlank() ? null : s;
    }

    private static String clean(String s) {
        return s.replaceAll("[^0-9A-Za-z]", "").toUpperCase(Locale.ROOT);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
