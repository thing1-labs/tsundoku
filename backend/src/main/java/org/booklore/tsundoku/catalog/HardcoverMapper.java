package org.booklore.tsundoku.catalog;

import org.booklore.tsundoku.catalog.Catalog.*;
import tools.jackson.databind.JsonNode;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Turns Hardcover GraphQL and search (Typesense) JSON into {@link Catalog} records.
 * Pure functions, tested against recorded responses.
 */
public final class HardcoverMapper {

    public static final String PREFIX = "hardcover:";
    private static final String SITE = "https://hardcover.app";
    private static final Set<String> AUTHOR_ROLES = Set.of("", "author");

    private HardcoverMapper() {
    }

    public static String id(Object hardcoverId) {
        return PREFIX + hardcoverId;
    }

    /** "hardcover:606526" → 606526. Empty for anything else. */
    public static OptionalLong parseId(String catalogId) {
        if (catalogId == null || !catalogId.startsWith(PREFIX)) {
            return OptionalLong.empty();
        }
        try {
            long n = Long.parseLong(catalogId.substring(PREFIX.length()));
            return n > 0 ? OptionalLong.of(n) : OptionalLong.empty();
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    // ---- books ---------------------------------------------------------------------------------

    /** A book from a GraphQL {@code books} / {@code book_series.book} selection. */
    public static Book book(JsonNode b) {
        List<SeriesRef> series = new ArrayList<>();
        for (JsonNode bs : b.path("book_series")) {
            JsonNode s = bs.path("series");
            if (!s.isMissingNode() && !s.isNull() && !holdsAStoryFrom(bs)) {
                series.add(new SeriesRef(id(s.path("id").asLong()), str(s, "name"), flt(bs, "position"), authorId(s)));
            }
        }
        Boolean hasAudio = b.has("default_audio_edition_id") ? !b.path("default_audio_edition_id").isNull() : null;
        Boolean hasEbook = b.has("default_ebook_edition_id") ? !b.path("default_ebook_edition_id").isNull() : null;
        // Tsundoku: editions, where the query asked for them, give ISBNs, ASINs and regional titles (hl-67n.39)
        Set<String> isbns = new LinkedHashSet<>();
        Set<String> asins = new LinkedHashSet<>();
        Set<String> titles = new LinkedHashSet<>();
        String title = str(b, "title");
        for (JsonNode e : b.path("editions")) {
            addIfPresent(isbns, str(e, "isbn_13"));
            addIfPresent(isbns, str(e, "isbn_10"));
            addIfPresent(asins, str(e, "asin"));
            String editionTitle = str(e, "title");
            if (editionTitle != null && !editionTitle.isBlank() && !editionTitle.equalsIgnoreCase(title)) {
                titles.add(editionTitle.trim());
            }
        }
        return new Book(id(b.path("id").asLong()), title, str(b, "subtitle"), str(b, "description"),
                str(b.path("image"), "url"), integer(b, "release_year"), dbl(b, "rating"), integer(b, "users_count"),
                authors(b.path("contributions")), series, b.path("compilation").asBoolean(false), hasEbook, hasAudio,
                List.copyOf(isbns), url("books", str(b, "slug")), List.copyOf(asins), List.copyOf(titles),
                languages(b.path("langs")));
    }

    /** Tsundoku: the languages of a book's editions ("langs", one per language), two-letter codes where there is one (hl-67n.25). */
    static List<String> languages(JsonNode langs) {
        Set<String> out = new LinkedHashSet<>();
        for (JsonNode l : langs) {
            JsonNode lang = l.path("language");
            String code = str(lang, "code2");
            if (code == null || code.isBlank()) {
                code = str(lang, "code3");
            }
            if (code != null && !code.isBlank()) {
                out.add(code.trim().toLowerCase(java.util.Locale.ROOT));
            }
        }
        return List.copyOf(out);
    }

    private static void addIfPresent(Set<String> out, String value) {
        if (value != null && !value.isBlank()) {
            out.add(value.trim());
        }
    }

    /** A book hit from {@code search(query_type: "Book")}. */
    public static Book searchBook(JsonNode d) {
        List<SeriesRef> series = new ArrayList<>();
        JsonNode fs = d.path("featured_series");
        JsonNode s = fs.path("series");
        if (!s.isMissingNode() && !s.isNull()) {
            series.add(new SeriesRef(id(s.path("id").asLong()), str(s, "name"), flt(fs, "position")));
        }
        List<String> isbns = new ArrayList<>();
        for (JsonNode i : d.path("isbns")) {
            if (i.isString() && !i.stringValue().isBlank()) {
                isbns.add(i.stringValue());
            }
        }
        return new Book(id(d.path("id").asString()), str(d, "title"), str(d, "subtitle"), str(d, "description"),
                str(d.path("image"), "url"), integer(d, "release_year"), dbl(d, "rating"), integer(d, "users_count"),
                authors(d.path("contributions")), series, d.path("compilation").asBoolean(false),
                bool(d, "has_ebook"), bool(d, "has_audiobook"), isbns, url("books", str(d, "slug")));
    }

    // ---- authors and series --------------------------------------------------------------------

    public static Author author(JsonNode a) {
        return new Author(id(a.path("id").asString()), str(a, "name"), str(a, "bio"), str(a.path("image"), "url"),
                integer(a, "books_count"), List.of(), url("authors", str(a, "slug")));
    }

    public static Author searchAuthor(JsonNode d) {
        List<String> knownFor = new ArrayList<>();
        for (JsonNode t : d.path("books")) {
            if (t.isString() && knownFor.size() < 3) {
                knownFor.add(t.stringValue());
            }
        }
        return new Author(id(d.path("id").asString()), str(d, "name"), null, str(d.path("image"), "url"),
                integer(d, "books_count"), knownFor, url("authors", str(d, "slug")));
    }

    public static Series searchSeries(JsonNode d) {
        String authorName = str(d, "author_name");
        if (authorName == null) {
            authorName = str(d.path("author"), "name");
        }
        return new Series(id(d.path("id").asString()), str(d, "name"), authorName, integer(d, "books_count"),
                integer(d, "primary_books_count"), url("series", str(d, "slug")));
    }

    /** {@code series_by_pk} with its {@code book_series}. */
    public static SeriesDetail seriesDetail(JsonNode s) {
        Series series = new Series(id(s.path("id").asLong()), str(s, "name"), str(s.path("author"), "name"),
                integer(s, "books_count"), integer(s, "primary_books_count"), url("series", str(s, "slug")));
        List<SeriesEntry> entries = new ArrayList<>();
        for (JsonNode bs : s.path("book_series")) {
            JsonNode b = bs.path("book");
            if (b.isMissingNode() || b.isNull() || holdsAStoryFrom(bs)) {
                continue;
            }
            Book book = book(b);
            if (book.series().isEmpty()) {
                // The series query doesn't select book_series again; put this series on the book.
                book = withSeries(book, List.of(new SeriesRef(series.id(), series.name(), flt(bs, "position"), authorId(s))));
            }
            entries.add(new SeriesEntry(flt(bs, "position"), book));
        }
        return new SeriesDetail(series, entries);
    }

    /**
     * Hardcover files an anthology under a series when it holds one story from it, and says so
     * only in the free-text details: "1.5 - A Separate War" (Far Horizons in The Forever War),
     * ' "Temptation' (The Space Opera Renaissance in The Uplift Saga). A plain number or range
     * ("2", "1.5", "1-3") is an ordinary place in the series.
     */
    static boolean holdsAStoryFrom(JsonNode bookSeries) {
        String details = bookSeries.path("details").isString() ? bookSeries.path("details").stringValue() : null;
        return details != null && STORY_DETAILS.matcher(details).find();
    }

    private static final Pattern STORY_DETAILS =
            Pattern.compile("^\\s*(?:[\"“'‘]|\\d+(?:\\.\\d+)?\\s+[-–—]\\s+\\D)");

    private static String authorId(JsonNode series) {
        JsonNode id = series.path("author").path("id");
        return id.isMissingNode() || id.isNull() ? null : id(id.asString());
    }

    // ---- editions ------------------------------------------------------------------------------

    public static Edition edition(JsonNode e) {
        String reading = str(e.path("reading_format"), "format");
        String editionFormat = str(e, "edition_format");
        String physical = str(e, "physical_format");
        List<String> narrators = new ArrayList<>();
        for (JsonNode c : e.path("contributions")) {
            String role = str(c, "contribution");
            String name = str(c.path("author"), "name");
            if (role != null && role.toLowerCase(Locale.ROOT).contains("narrat") && name != null) {
                narrators.add(name);
            }
        }
        String label = editionFormat != null ? editionFormat : physical != null ? physical : reading;
        return new Edition(id(e.path("id").asLong()), format(reading, editionFormat, physical), label,
                str(e, "isbn_13"), str(e, "isbn_10"), str(e, "asin"), str(e.path("publisher"), "name"),
                integer(e, "release_year"), str(e.path("language"), "language"), integer(e, "pages"),
                integer(e, "audio_seconds"), narrators, str(e.path("image"), "url"));
    }

    /**
     * Hardcover's reading_format is Read / Listened / Ebook. "Read" covers both print and some
     * ebooks (an "Epub" edition is "Read"), so the edition and physical format decide.
     */
    static EditionFormat format(String reading, String editionFormat, String physical) {
        String r = reading == null ? "" : reading.toLowerCase(Locale.ROOT);
        if (r.equals("listened")) {
            return EditionFormat.AUDIOBOOK;
        }
        if (r.equals("ebook")) {
            return EditionFormat.EBOOK;
        }
        String f = ((editionFormat == null ? "" : editionFormat) + " " + (physical == null ? "" : physical))
                .toLowerCase(Locale.ROOT);
        if (f.contains("audio") || f.contains("audible") || f.matches(".*\\bcd\\b.*")) {
            return EditionFormat.AUDIOBOOK;
        }
        if (f.contains("epub") || f.contains("kindle") || f.contains("ebook") || f.contains("e-book")
                || f.contains("digital") || f.contains("pdf")) {
            return EditionFormat.EBOOK;
        }
        if (f.contains("paperback") || f.contains("hardcover") || f.contains("hardback") || f.contains("mass market")
                || f.contains("print") || f.contains("binding")) {
            return EditionFormat.PRINT;
        }
        return EditionFormat.UNKNOWN;
    }

    // ---- helpers -------------------------------------------------------------------------------

    /** Search results arrive as {@code {hits: [{document}]}}; older shapes were bare arrays. */
    public static List<JsonNode> searchDocuments(JsonNode results) {
        JsonNode hits = results.has("hits") ? results.path("hits") : results;
        List<JsonNode> docs = new ArrayList<>();
        for (JsonNode h : hits) {
            docs.add(h.has("document") ? h.path("document") : h);
        }
        return docs;
    }

    static Book withSeries(Book b, List<SeriesRef> series) {
        return new Book(b.id(), b.title(), b.subtitle(), b.description(), b.imageUrl(), b.releaseYear(), b.rating(),
                b.usersCount(), b.authors(), series, b.compilation(), b.hasEbook(), b.hasAudiobook(), b.isbns(), b.url(),
                b.asins(), b.editionTitles(), b.languages());
    }

    /** Authors only: Hardcover leaves the main author's role empty, and lists narrators etc. too. */
    private static List<AuthorRef> authors(JsonNode contributions) {
        List<AuthorRef> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode c : contributions) {
            String role = str(c, "contribution");
            if (role != null && !AUTHOR_ROLES.contains(role.trim().toLowerCase(Locale.ROOT))) {
                continue;
            }
            JsonNode a = c.path("author");
            String name = str(a, "name");
            if (name != null && seen.add(name)) {
                out.add(new AuthorRef(a.has("id") ? id(a.path("id").asString()) : null, name));
            }
        }
        return out;
    }

    private static String url(String kind, String slug) {
        return slug == null ? null : SITE + "/" + kind + "/" + slug;
    }

    static String str(JsonNode n, String field) {
        JsonNode v = n.path(field);
        if (v.isMissingNode() || v.isNull()) {
            return null;
        }
        String s = v.asString().trim();
        return s.isEmpty() ? null : s;
    }

    private static Integer integer(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isNumber() ? Integer.valueOf(v.asInt()) : null;
    }

    private static Double dbl(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isNumber() ? Double.valueOf(v.asDouble()) : null;
    }

    private static Float flt(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isNumber() ? Float.valueOf((float) v.asDouble()) : null;
    }

    private static Boolean bool(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isBoolean() ? Boolean.valueOf(v.asBoolean()) : null;
    }
}
