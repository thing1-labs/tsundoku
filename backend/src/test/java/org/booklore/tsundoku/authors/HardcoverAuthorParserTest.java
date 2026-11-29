package org.booklore.tsundoku.authors;

import org.booklore.model.dto.AuthorSearchResult;
import org.booklore.model.enums.AuthorMetadataSource;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.booklore.tsundoku.discovery.CatalogLinkService;
import org.booklore.tsundoku.discovery.CatalogLinkService.Resolution;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Hardcover as a source on Grimmory's author pages: search, lookup by id, Quick Match (hl-67n.24 coverage). */
@ExtendWith(MockitoExtension.class)
class HardcoverAuthorParserTest {

    @Mock private CatalogService catalog;
    @Mock private CatalogLinkService links;

    private HardcoverAuthorParser parser;

    @BeforeEach
    void setUp() {
        parser = new HardcoverAuthorParser(catalog, links);
    }

    private static Catalog.Author author(String id, String name, String bio, String image, List<String> knownFor) {
        return new Catalog.Author(id, name, bio, image, 10, knownFor, "https://hardcover.app/authors/x");
    }

    private static <T> Cached<T> cached(T value) {
        return new Cached<>(value, Instant.parse("2026-11-18T00:00:00Z"), false, null);
    }

    private static CatalogUnavailableException unavailable() {
        return new CatalogUnavailableException(Reason.QUOTA_EXHAUSTED, "daily quota used");
    }

    @Test
    void searchShowsWhatAnAuthorIsKnownForWhenThereIsNoBio() {
        when(catalog.searchAuthors("Will Wight")).thenReturn(cached(new CatalogService.AuthorHits(List.of(
                author("hardcover:1", "Will Wight", null, null, List.of("Cradle", "The Traveler's Gate")),
                author("hardcover:2", "Will Wight", "A different one.", null, List.of("Something"))))));

        List<AuthorSearchResult> r = parser.searchAuthors("Will Wight", "us");

        assertThat(r).hasSize(2);
        assertThat(r.get(0).getAsin()).isEqualTo("hardcover:1");
        assertThat(r.get(0).getSource()).isEqualTo(AuthorMetadataSource.HARDCOVER);
        assertThat(r.get(0).getDescription()).isEqualTo("Known for: Cradle, The Traveler's Gate");
        assertThat(r.get(1).getDescription()).isEqualTo("A different one.");
    }

    @Test
    void searchWithNeitherBioNorKnownForLeavesTheDescriptionEmpty() {
        when(catalog.searchAuthors("Nobody")).thenReturn(cached(new CatalogService.AuthorHits(List.of(
                author("hardcover:3", "Nobody", null, null, List.of())))));
        assertThat(parser.searchAuthors("Nobody", "us")).singleElement()
                .satisfies(a -> assertThat(a.getDescription()).isNull());
    }

    @Test
    void searchReturnsAtMostTenAuthors() {
        List<Catalog.Author> many = IntStream.rangeClosed(1, 25)
                .mapToObj(i -> author("hardcover:" + i, "Smith " + i, "bio", null, List.of())).toList();
        when(catalog.searchAuthors("Smith")).thenReturn(cached(new CatalogService.AuthorHits(many)));
        assertThat(parser.searchAuthors("Smith", "us")).hasSize(10);
    }

    @Test
    void searchWhileHardcoverIsUnavailableIsAnEmptyListNotAnError() {
        when(catalog.searchAuthors(anyString())).thenThrow(unavailable());
        assertThat(parser.searchAuthors("Will Wight", "us")).isEmpty();
    }

    @Test
    void aRealAsinIsLeftToTheOtherSources() {
        assertThat(parser.getAuthorByAsin("B00ABCDEF0", "us")).isNull();
        verifyNoInteractions(catalog);
    }

    @Test
    void aHardcoverIdIsLookedUpAsAProfile() {
        when(catalog.authorProfile("hardcover:1"))
                .thenReturn(Optional.of(cached(author("hardcover:1", "Will Wight", "Bio.", "https://img/1.jpg", List.of()))));
        AuthorSearchResult r = parser.getAuthorByAsin("hardcover:1", "us");
        assertThat(r.getName()).isEqualTo("Will Wight");
        assertThat(r.getImageUrl()).isEqualTo("https://img/1.jpg");
    }

    @Test
    void aHardcoverIdWithNoProfileOrNoServiceGivesNothing() {
        when(catalog.authorProfile("hardcover:404")).thenReturn(Optional.empty());
        when(catalog.authorProfile("hardcover:5")).thenThrow(unavailable());
        assertThat(parser.getAuthorByAsin("hardcover:404", "us")).isNull();
        assertThat(parser.getAuthorByAsin("hardcover:5", "us")).isNull();
    }

    @Test
    void quickSearchByNameAloneIsNeverAnswered() {
        assertThat(parser.quickSearch("Will Wight", "us")).isNull();
        verifyNoInteractions(catalog, links);
    }

    @Test
    void quickMatchUsesTheAuthorLinkNotTheName() {
        when(links.author(7L)).thenReturn(new Resolution("hardcover:1", "Will Wight", false));
        when(catalog.authorProfile("hardcover:1"))
                .thenReturn(Optional.of(cached(author("hardcover:1", "Will Wight", "Bio.", null, List.of()))));

        assertThat(parser.matchLibraryAuthor(7L)).get()
                .satisfies(r -> assertThat(r.getAsin()).isEqualTo("hardcover:1"));
        verify(catalog, never()).searchAuthors(anyString());
    }

    @Test
    void quickMatchGivesUpWhenTheAuthorCannotBeIdentified() {
        when(links.author(7L)).thenReturn(new Resolution(null, null, false));
        assertThat(parser.matchLibraryAuthor(7L)).isEmpty();
        verifyNoInteractions(catalog);
    }

    @Test
    void quickMatchIgnoresAProfileWithNeitherBioNorPhoto() {
        when(links.author(7L)).thenReturn(new Resolution("hardcover:1", "Will Wight", false));
        when(catalog.authorProfile("hardcover:1"))
                .thenReturn(Optional.of(cached(author("hardcover:1", "Will Wight", "  ", "", List.of()))));
        assertThat(parser.matchLibraryAuthor(7L)).isEmpty();
    }

    @Test
    void quickMatchWhileHardcoverIsUnavailableIsEmpty() {
        when(links.author(7L)).thenThrow(unavailable());
        assertThat(parser.matchLibraryAuthor(7L)).isEmpty();
    }

    @Test
    void aPhotoAloneCountsAsInfo() {
        assertThat(HardcoverAuthorParser.hasInfo(author("hardcover:1", "X", null, "https://img/1.jpg", List.of()))).isTrue();
        assertThat(HardcoverAuthorParser.hasInfo(author("hardcover:1", "X", null, null, List.of()))).isFalse();
    }

    @Test
    void aMatchTabChoiceIsRememberedAsTheAuthorLink() {
        AuthorSearchResult chosen = AuthorSearchResult.builder().asin("hardcover:1").name("Will Wight").build();
        parser.remember(7L, chosen);
        verify(links).chooseAuthor(7L, "hardcover:1", "Will Wight");
    }
}
