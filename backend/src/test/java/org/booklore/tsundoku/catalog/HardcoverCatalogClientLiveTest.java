package org.booklore.tsundoku.catalog;

import org.booklore.model.dto.settings.AppSettings;
import org.booklore.model.dto.settings.MetadataProviderSettings;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.tsundoku.catalog.Catalog.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs every catalogue query against the real Hardcover API, to catch schema changes.
 * Only runs when TSUNDOKU_HC_LIVE_KEY holds a Hardcover key (about 10 requests of the daily quota).
 */
@EnabledIfEnvironmentVariable(named = "TSUNDOKU_HC_LIVE_KEY", matches = ".+")
class HardcoverCatalogClientLiveTest {

    private HardcoverCatalogClient client;

    @BeforeEach
    void setUp() {
        MetadataProviderSettings.Hardcover hc = new MetadataProviderSettings.Hardcover();
        hc.setEnabled(true);
        hc.setApiKey(System.getenv("TSUNDOKU_HC_LIVE_KEY"));
        MetadataProviderSettings providers = new MetadataProviderSettings();
        providers.setHardcover(hc);
        AppSettingService settings = mock(AppSettingService.class);
        when(settings.getAppSettings()).thenReturn(AppSettings.builder().metadataProviderSettings(providers).build());
        client = new HardcoverCatalogClient(RestClient.create(), JsonMapper.builder().build(), settings);
    }

    @Test
    void everyQueryAnswers() {
        List<Author> authors = client.searchAuthors("Will Wight", 3);
        assertThat(authors).extracting(Author::name).contains("Will Wight");

        List<Series> series = client.searchSeries("Cradle Will Wight", 3);
        assertThat(series).extracting(Series::name).contains("Cradle");

        List<Book> books = client.searchBooks("Waybound", 3);
        assertThat(books).isNotEmpty();
        Book waybound = books.getFirst();
        assertThat(waybound.series()).extracting(SeriesRef::name).contains("Cradle");
        System.out.println("search book: " + waybound.id() + " " + waybound.title() + " " + waybound.series()
                + " ebook=" + waybound.hasEbook() + " audio=" + waybound.hasAudiobook() + " isbns=" + waybound.isbns().size());

        long authorId = HardcoverMapper.parseId(authors.getFirst().id()).orElseThrow();
        AuthorDetail detail = client.author(authorId).orElseThrow();
        System.out.println("author works: " + detail.works().size() + ", first " + detail.works().getFirst().title());
        assertThat(detail.works()).extracting(Book::title).contains("Unsouled", "Waybound");

        long seriesId = HardcoverMapper.parseId(series.getFirst().id()).orElseThrow();
        SeriesDetail cradle = client.series(seriesId).orElseThrow();
        System.out.println("series entries: " + cradle.entries().stream().map(e -> e.position() + " " + e.book().title()).toList());
        assertThat(cradle.entries()).extracting(e -> e.book().title()).contains("Unsouled", "Waybound")
                .doesNotContain("Cradle: Foundation");

        long bookId = HardcoverMapper.parseId(waybound.id()).orElseThrow();
        assertThat(client.books(List.of(bookId))).extracting(Book::title).containsExactly(waybound.title());

        List<Edition> editions = client.editions(bookId);
        editions.forEach(e -> System.out.println("edition " + e.format() + " " + e.formatLabel() + " " + e.isbn13()
                + " " + e.asin() + " narrators=" + e.narrators()));
        assertThat(editions).extracting(Edition::format).contains(Catalog.EditionFormat.AUDIOBOOK, Catalog.EditionFormat.EBOOK);
        System.out.println("quota: " + client.quota());
        assertThat(client.quota().dailyRemaining()).isNotNull();
    }
}
