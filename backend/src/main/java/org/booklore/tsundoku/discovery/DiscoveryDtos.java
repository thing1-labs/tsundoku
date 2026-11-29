package org.booklore.tsundoku.discovery;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.wants.WantDtos.OwnedView;

import java.time.Instant;
import java.util.List;

public final class DiscoveryDtos {

    private DiscoveryDtos() {
    }

    /** Where the data came from; {@code stale} with a {@code problem} when the provider failed and a cached copy stands in. */
    public record Source(String provider, Instant fetchedAt, boolean stale, String problem) {
    }

    /** The current user's wishlist entry for a book. */
    public record MyWant(long id, String status, String formats, String note) {
    }

    /** A catalogue book with what we know locally: owned, wanted, and (admins) open requests from others. */
    public record BookView(Catalog.Book book, OwnedView owned, MyWant want, int openRequests) {
    }

    /** Books of one series on an author page; {@code series} is null for standalones. */
    public record Group(Catalog.SeriesRef series, List<BookView> books) {
    }

    public record LinkView(String catalogId, String catalogName, boolean chosenByUser, boolean found) {
    }

    public record AuthorPage(
            Catalog.Author author,
            Long localAuthorId,
            List<Group> groups,
            List<BookView> collections,
            List<BookView> rarelyRead,
            int ownedCount,
            int bookCount,
            LinkView link,
            Source source) {
    }

    public record Entry(Float position, BookView book) {
    }

    public record SeriesPage(
            Catalog.Series series,
            List<Entry> entries,
            int ownedNumbered,
            int numbered,
            LinkView link,
            Source source) {
    }

    public record BookPage(BookView book, List<Catalog.Edition> editions, Source source) {
    }

    public record AuthorHit(Catalog.Author author, Long localAuthorId) {
    }

    public record SearchPage(List<AuthorHit> authors, List<Catalog.Series> series, List<BookView> books, Source source) {
    }

    public record Status(String provider, boolean configured, Long dailyRemaining, Instant dailyResetAt) {
    }

    /** Body of a 503: the provider failed and nothing was cached. */
    public record Problem(String reason, String message, Instant retryAfter) {
    }

    public record LinkRequest(@NotBlank @Size(max = 64) String catalogId, @Size(max = 255) String catalogName) {
    }
}
