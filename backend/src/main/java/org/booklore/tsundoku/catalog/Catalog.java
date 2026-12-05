package org.booklore.tsundoku.catalog;

import java.util.List;

/**
 * Tsundoku F2: books, authors and series as a metadata provider knows them, owned or not.
 *
 * <p>Ids are "provider:id" strings, for example {@code hardcover:606526}, so a second provider
 * (Open Library) can be added without changing the API or the wishlist table.
 */
public final class Catalog {

    private Catalog() {
    }

    public enum EditionFormat {EBOOK, AUDIOBOOK, PRINT, UNKNOWN}

    public record AuthorRef(String id, String name) {
    }

    /**
     * A book's place in a series. Position is null for extras such as "Stories from Cradle".
     * authorId is the series' own author when the catalogue names one (an anthology series names
     * its editor), so an author's page can leave out series that belong to someone else.
     */
    public record SeriesRef(String id, String name, Float position, String authorId) {
        public SeriesRef(String id, String name, Float position) {
            this(id, name, position, null);
        }
    }

    public record Book(
            String id,
            String title,
            String subtitle,
            String description,
            String imageUrl,
            Integer releaseYear,
            Double rating,
            Integer usersCount,
            List<AuthorRef> authors,
            List<SeriesRef> series,
            boolean compilation,
            Boolean hasEbook,
            Boolean hasAudiobook,
            List<String> isbns,
            String url,
            List<String> asins,
            List<String> editionTitles,
            List<String> languages) {

        /**
         * Tsundoku: ASINs and other editions' titles, where the query asked for editions (hl-67n.39);
         * the languages its editions come in, as ISO 639 codes, empty when unknown (hl-67n.25).
         */
        public Book {
            asins = asins == null ? List.of() : asins;
            editionTitles = editionTitles == null ? List.of() : editionTitles;
            languages = languages == null ? List.of() : languages;
        }

        public Book(String id, String title, String subtitle, String description, String imageUrl, Integer releaseYear,
                    Double rating, Integer usersCount, List<AuthorRef> authors, List<SeriesRef> series, boolean compilation,
                    Boolean hasEbook, Boolean hasAudiobook, List<String> isbns, String url, List<String> asins,
                    List<String> editionTitles) {
            this(id, title, subtitle, description, imageUrl, releaseYear, rating, usersCount, authors, series, compilation,
                    hasEbook, hasAudiobook, isbns, url, asins, editionTitles, List.of());
        }

        public Book(String id, String title, String subtitle, String description, String imageUrl, Integer releaseYear,
                    Double rating, Integer usersCount, List<AuthorRef> authors, List<SeriesRef> series, boolean compilation,
                    Boolean hasEbook, Boolean hasAudiobook, List<String> isbns, String url) {
            this(id, title, subtitle, description, imageUrl, releaseYear, rating, usersCount, authors, series, compilation,
                    hasEbook, hasAudiobook, isbns, url, List.of(), List.of(), List.of());
        }
    }

    public record Author(
            String id,
            String name,
            String bio,
            String imageUrl,
            Integer booksCount,
            List<String> knownFor,
            String url) {
    }

    public record Series(
            String id,
            String name,
            String authorName,
            Integer booksCount,
            Integer primaryBooksCount,
            String url) {
    }

    public record SeriesEntry(Float position, Book book) {
    }

    public record SeriesDetail(Series series, List<SeriesEntry> entries) {
    }

    public record AuthorDetail(Author author, List<Book> works) {
    }

    public record Edition(
            String id,
            EditionFormat format,
            String formatLabel,
            String isbn13,
            String isbn10,
            String asin,
            String publisher,
            Integer releaseYear,
            String language,
            Integer pages,
            Integer audioSeconds,
            List<String> narrators,
            String imageUrl) {
    }

    public record BookDetail(Book book, List<Edition> editions) {
    }

    public record SearchResults(List<Author> authors, List<Series> series, List<Book> books) {
    }
}
