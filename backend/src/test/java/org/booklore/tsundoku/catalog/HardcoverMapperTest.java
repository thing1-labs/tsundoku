package org.booklore.tsundoku.catalog;

import org.booklore.tsundoku.catalog.Catalog.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Mapping of recorded Hardcover responses (tests/resources/tsundoku/hardcover, 2026-11-13). */
class HardcoverMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    static JsonNode fixture(String name) {
        try (InputStream in = HardcoverMapperTest.class.getResourceAsStream("/tsundoku/hardcover/" + name + ".json")) {
            return JSON.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void mapsAuthorSearchHits() {
        List<Author> authors = HardcoverMapper.searchDocuments(fixture("search-authors").path("data").path("search").path("results"))
                .stream().map(HardcoverMapper::searchAuthor).toList();
        Author wight = authors.getFirst();
        assertThat(wight.id()).isEqualTo("hardcover:235980");
        assertThat(wight.name()).isEqualTo("Will Wight");
        assertThat(wight.booksCount()).isEqualTo(36);
        assertThat(wight.knownFor()).containsExactly("Unsouled", "Soulsmith", "Blackflame");
        assertThat(wight.imageUrl()).startsWith("https://assets.hardcover.app/");
        assertThat(wight.url()).isEqualTo("https://hardcover.app/authors/will-wight");
    }

    @Test
    void mapsSeriesSearchHitsWithTheirAuthor() {
        Series cradle = HardcoverMapper.searchDocuments(fixture("search-series").path("data").path("search").path("results"))
                .stream().map(HardcoverMapper::searchSeries).findFirst().orElseThrow();
        assertThat(cradle.id()).isEqualTo("hardcover:4968");
        assertThat(cradle.authorName()).isEqualTo("Will Wight");
        assertThat(cradle.primaryBooksCount()).isEqualTo(12);
    }

    @Test
    void mapsBookSearchHitsWithFeaturedSeriesFormatsAndIsbns() {
        Book waybound = HardcoverMapper.searchDocuments(fixture("search-books").path("data").path("search").path("results"))
                .stream().map(HardcoverMapper::searchBook).findFirst().orElseThrow();
        assertThat(waybound.id()).isEqualTo("hardcover:606526");
        assertThat(waybound.series()).containsExactly(new SeriesRef("hardcover:4968", "Cradle", 12f));
        assertThat(waybound.authors()).extracting(AuthorRef::name).containsExactly("Will Wight");
        assertThat(waybound.hasEbook()).isTrue();
        assertThat(waybound.hasAudiobook()).isTrue();
        assertThat(waybound.isbns()).contains("9781959001676");
        assertThat(waybound.releaseYear()).isEqualTo(2023);
    }

    @Test
    void mapsAuthorWorksAndKeepsOnlyAuthorCredits() {
        List<Book> works = HardcoverMapper.searchDocuments(fixture("author-works").path("data").path("books"))
                .stream().map(HardcoverMapper::book).toList();
        assertThat(works).hasSize(38);
        Book unsouled = works.getFirst();
        assertThat(unsouled.title()).isEqualTo("Unsouled");
        assertThat(unsouled.series()).containsExactly(new SeriesRef("hardcover:4968", "Cradle", 1f));
        assertThat(unsouled.compilation()).isFalse();
        assertThat(works).filteredOn(Book::compilation).extracting(Book::title).contains("Cradle: Foundation");
        // An extra with no number keeps its series but no position.
        Book threshold = works.stream().filter(b -> b.title().startsWith("Threshold")).findFirst().orElseThrow();
        assertThat(threshold.series().getFirst().position()).isNull();
        assertThat(works).allSatisfy(b -> assertThat(b.authors()).extracting(AuthorRef::name).contains("Will Wight"));
    }

    @Test
    void mapsSeriesInReadingOrderAndPutsTheSeriesOnEachBook() {
        SeriesDetail cradle = HardcoverMapper.seriesDetail(fixture("series").path("data").path("series_by_pk"));
        assertThat(cradle.series().name()).isEqualTo("Cradle");
        assertThat(cradle.entries()).hasSize(13);
        assertThat(cradle.entries().get(11).position()).isEqualTo(12f);
        assertThat(cradle.entries().get(11).book().title()).isEqualTo("Waybound");
        assertThat(cradle.entries().get(11).book().series())
                .containsExactly(new SeriesRef("hardcover:4968", "Cradle", 12f, "hardcover:242194"));
        assertThat(cradle.entries().getLast().position()).isNull();
    }

    @Test
    void readsIsbnsAsinsAndOtherTitlesFromABooksEditions() {
        // Tsundoku (hl-67n.39)
        JsonNode b = JSON.readTree("""
                {"id": 328491, "title": "Harry Potter and the Philosopher's Stone", "contributions": [],
                 "editions": [
                   {"isbn_13": "9780590353427", "isbn_10": "059035342X", "asin": null, "title": "Harry Potter and the Sorcerer's Stone"},
                   {"isbn_13": null, "isbn_10": null, "asin": "B00728DYRO", "title": "Harry Potter and the Philosopher's Stone"},
                   {"isbn_13": "9780590353427", "isbn_10": null, "asin": "", "title": null}
                 ]}""");
        var book = HardcoverMapper.book(b);
        assertThat(book.isbns()).containsExactly("9780590353427", "059035342X");
        assertThat(book.asins()).containsExactly("B00728DYRO");
        assertThat(book.editionTitles()).containsExactly("Harry Potter and the Sorcerer's Stone");
    }

    @Test
    void aBookWithoutEditionsHasNoneOfThem() {
        var book = HardcoverMapper.book(JSON.readTree("{\"id\": 1, \"title\": \"Waybound\", \"contributions\": []}"));
        assertThat(book.isbns()).isEmpty();
        assertThat(book.asins()).isEmpty();
        assertThat(book.editionTitles()).isEmpty();
    }

    @Test
    void classifiesEditionsByFormat() {
        List<Edition> editions = HardcoverMapper.searchDocuments(fixture("editions").path("data").path("editions"))
                .stream().map(HardcoverMapper::edition).toList();
        assertThat(editions).filteredOn(e -> e.format() == EditionFormat.AUDIOBOOK).hasSize(4);
        Edition audible = editions.stream().filter(e -> "B0BXQHDHBH".equals(e.asin())).findFirst().orElseThrow();
        assertThat(audible.narrators()).containsExactly("Travis Baldree");
        assertThat(audible.audioSeconds()).isEqualTo(58380);
        Edition epub = editions.stream().filter(e -> "9781959001119".equals(e.isbn13())).findFirst().orElseThrow();
        assertThat(epub.format()).isEqualTo(EditionFormat.EBOOK);
        assertThat(epub.formatLabel()).isEqualTo("Epub");
    }

    @Test
    void readFormatIsDecidedByTheEditionFormat() {
        assertThat(HardcoverMapper.format("Read", "Epub", null)).isEqualTo(EditionFormat.EBOOK);
        assertThat(HardcoverMapper.format("Read", null, "Paperback")).isEqualTo(EditionFormat.PRINT);
        assertThat(HardcoverMapper.format("Read", "Audio CD", null)).isEqualTo(EditionFormat.AUDIOBOOK);
        assertThat(HardcoverMapper.format("Read", null, null)).isEqualTo(EditionFormat.UNKNOWN);
        assertThat(HardcoverMapper.format("Listened", "Kindle", null)).isEqualTo(EditionFormat.AUDIOBOOK);
        assertThat(HardcoverMapper.format("Ebook", null, null)).isEqualTo(EditionFormat.EBOOK);
    }

    @Test
    void parsesOnlyHardcoverIds() {
        assertThat(HardcoverMapper.parseId("hardcover:606526")).hasValue(606526);
        assertThat(HardcoverMapper.parseId("openlibrary:OL1W")).isEmpty();
        assertThat(HardcoverMapper.parseId("hardcover:-1")).isEmpty();
        assertThat(HardcoverMapper.parseId("hardcover:abc")).isEmpty();
        assertThat(HardcoverMapper.parseId(null)).isEmpty();
    }

    @Test
    void anAnthologyHoldingOneStoryFromASeriesIsNotPartOfIt() {
        // The Space Opera Renaissance and Far Horizons as Hardcover had them on 2026-11-21 (series report, hl-67n.28)
        Book b = HardcoverMapper.book(JSON.readTree("""
                {"id": 1, "title": "Far Horizons", "book_series": [
                  {"position": 1.5, "details": "1.5 - A Separate War", "series": {"id": 10, "name": "The Forever War", "author": {"id": 7}}},
                  {"position": 0, "details": " \\"Temptation", "series": {"id": 11, "name": "The Uplift Saga"}},
                  {"position": 5.5, "details": "5.5", "series": {"id": 12, "name": "Galactic Center", "author": {"id": 8}}},
                  {"position": 1, "details": "1-3", "series": {"id": 13, "name": "Omnibus"}},
                  {"position": null, "details": null, "series": {"id": 14, "name": "Brainship"}}]}"""));
        assertThat(b.series()).extracting(SeriesRef::name).containsExactly("Galactic Center", "Omnibus", "Brainship");
        assertThat(b.series().getFirst().authorId()).isEqualTo("hardcover:8");
        assertThat(b.series().get(1).authorId()).isNull();
    }

    @Test
    void aSeriesPageLeavesOutAnthologiesHoldingOneStory() {
        SeriesDetail d = HardcoverMapper.seriesDetail(JSON.readTree("""
                {"id": 10, "name": "The Forever War", "author": {"id": 7, "name": "Joe Haldeman"}, "book_series": [
                  {"position": 1, "details": "1", "book": {"id": 1, "title": "The Forever War"}},
                  {"position": 1.5, "details": "1.5 - A Separate War", "book": {"id": 2, "title": "Far Horizons"}},
                  {"position": 2, "details": "2", "book": {"id": 3, "title": "Forever Free"}}]}"""));
        assertThat(d.entries()).extracting(e -> e.book().title()).containsExactly("The Forever War", "Forever Free");
        assertThat(d.entries().getFirst().book().series().getFirst().authorId()).isEqualTo("hardcover:7");
    }

    @Test
    void aBooksLanguagesComeFromItsEditionsTwoLetterCodesFirst() {
        JsonNode b = JSON.readTree("""
                {"id": 1, "title": "Hyperion", "langs": [
                  {"language": {"code2": "en", "code3": "eng"}},
                  {"language": {"code2": "FR", "code3": "fra"}},
                  {"language": {"code2": null, "code3": "haw"}},
                  {"language": null},
                  {"language": {"code2": "en", "code3": "eng"}}]}""");
        assertThat(HardcoverMapper.book(b).languages()).containsExactly("en", "fr", "haw");
        assertThat(HardcoverMapper.book(JSON.readTree("{\"id\": 2, \"title\": \"X\"}")).languages()).isEmpty();
    }
}
