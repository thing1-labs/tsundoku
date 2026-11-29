package org.booklore.tsundoku.matching;

import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.repository.BookMetadataRepository;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogCache;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.HardcoverCatalogClient;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookMatchServiceTest {

    @Mock
    BookMetadataRepository repo;
    @Mock
    CatalogService catalog;
    @Mock
    PlatformTransactionManager txManager;
    @Mock
    LocalLibrary localLibrary;
    BookMatchService service;

    @BeforeEach
    void setUp() {
        service = new BookMatchService(repo, catalog, new TransactionTemplate(txManager), localLibrary);
    }

    private static Catalog.Edition edition(String isbn13, String asin) {
        return new Catalog.Edition("e", null, null, isbn13, null, asin, null, null, null, null, null, List.of(), null);
    }

    private void picked() {
        Catalog.Book book = new Catalog.Book("hardcover:1464466", "This Inevitable Ruin", null, null, null, 2024, null, null,
                List.of(), List.of(), false, true, true, List.of("9798344591230"), "https://hardcover.app/books/this-inevitable-ruin");
        Catalog.BookDetail detail = new Catalog.BookDetail(book, List.of(edition("9798344591230", null), edition(null, "B0DJWKWV8W")));
        when(catalog.book("hardcover:1464466")).thenReturn(Optional.of(new CatalogCache.Cached<>(detail, Instant.now(), false, null)));
    }

    @Test
    void locksTheHardcoverIdsAndClearsIdsFromAnotherBook() {
        BookMetadataEntity m = BookMetadataEntity.builder().bookId(527L).title("This Inevitable Ruin_ Dungeon Crawler Carl - Matt Dinniman")
                .isbn13("9780593820247").isbn10("059382024X").asin("B0DVFHQQM9").goodreadsId("31606264")
                .hardcoverId("dungeon-crawler-carl").hardcoverBookId("446681").build();
        when(repo.existsById(527L)).thenReturn(true);
        when(repo.findById(527L)).thenReturn(Optional.of(m));
        picked();

        BookMatchService.MatchResult r = service.match(527L, "hardcover:1464466");

        // isbn13 is the other book's: replaced by the picked book's own. isbn10 is foreign too, but
        // the picked book has no ISBN-10 to put in its place, so it stays rather than going empty.
        assertThat(r.cleared()).containsExactly("asin", "goodreadsId");
        assertThat(r.replaced()).containsExactly("isbn13");
        assertThat(m.getIsbn10()).isEqualTo("059382024X");
        assertThat(m.getHardcoverBookId()).isEqualTo("1464466");
        assertThat(m.getHardcoverId()).isEqualTo("this-inevitable-ruin");
        assertThat(m.getHardcoverBookIdLocked()).isTrue();
        assertThat(m.getHardcoverIdLocked()).isTrue();
        assertThat(m.getIsbn13()).isEqualTo("9798344591230");
        assertThat(m.getTitle()).isEqualTo("This Inevitable Ruin");
        verify(repo).save(m);
        verify(localLibrary).invalidate(); // the new match shows as owned at once
    }

    @Test
    void keepsIdsThatBelongToThePickedBookAndLockedOnes() {
        BookMetadataEntity m = BookMetadataEntity.builder().bookId(527L)
                .isbn13("979-8344591230").asin("B0DJWKWV8W").goodreadsId("216017751").goodreadsIdLocked(true)
                .isbn10("059382024X").isbn10Locked(true).title("My Own Title").titleLocked(true).build();
        when(repo.existsById(527L)).thenReturn(true);
        when(repo.findById(527L)).thenReturn(Optional.of(m));
        picked();

        BookMatchService.MatchResult r = service.match(527L, "hardcover:1464466");

        assertThat(r.cleared()).isEmpty();
        assertThat(r.replaced()).isEmpty();
        assertThat(m.getIsbn13()).isEqualTo("979-8344591230");
        assertThat(m.getIsbn10()).isEqualTo("059382024X");
        assertThat(m.getGoodreadsId()).isEqualTo("216017751");
        assertThat(m.getTitle()).isEqualTo("My Own Title");
    }

    @Test
    void anIsbnIsNeverLeftEmptyWhenThePickedBookHasNoneToGive() {
        BookMetadataEntity m = BookMetadataEntity.builder().bookId(527L).isbn13("9780593820247").build();
        when(repo.existsById(527L)).thenReturn(true);
        when(repo.findById(527L)).thenReturn(Optional.of(m));
        Catalog.Book book = new Catalog.Book("hardcover:9", "No ISBNs", null, null, null, 2024, null, null,
                List.of(), List.of(), false, true, false, List.of(), "https://hardcover.app/books/no-isbns");
        when(catalog.book("hardcover:9")).thenReturn(Optional.of(new CatalogCache.Cached<>(
                new Catalog.BookDetail(book, List.of(edition(null, "B0NOISBN00"))), Instant.now(), false, null)));

        BookMatchService.MatchResult r = service.match(527L, "hardcover:9");

        assertThat(m.getIsbn13()).isEqualTo("9780593820247");
        assertThat(r.replaced()).isEmpty();
        assertThat(r.cleared()).doesNotContain("isbn13");
    }

    @Test
    void aCutOffEditionListLeavesTheIsbnAlone() {
        // At the limit, Hardcover may have more editions than we were sent; an ISBN missing from
        // the list may still be one of the book's, so it is not replaced.
        BookMetadataEntity m = BookMetadataEntity.builder().bookId(527L).isbn13("9780000000002").build();
        when(repo.existsById(527L)).thenReturn(true);
        when(repo.findById(527L)).thenReturn(Optional.of(m));
        Catalog.Book book = new Catalog.Book("hardcover:7", "Popular Classic", null, null, null, 1900, null, null,
                List.of(), List.of(), false, true, true, List.of("9781111111113"), "https://hardcover.app/books/popular-classic");
        List<Catalog.Edition> editions = java.util.stream.IntStream.range(0, HardcoverCatalogClient.EDITION_LIMIT)
                .mapToObj(i -> edition("97811111" + String.format("%05d", i), null)).toList();
        when(catalog.book("hardcover:7")).thenReturn(Optional.of(new CatalogCache.Cached<>(
                new Catalog.BookDetail(book, editions), Instant.now(), false, null)));

        BookMatchService.MatchResult r = service.match(527L, "hardcover:7");

        assertThat(m.getIsbn13()).isEqualTo("9780000000002");
        assertThat(r.replaced()).isEmpty();
    }

    @Test
    void hardcoverIsAskedBeforeTheTransactionOpens() {
        when(repo.existsById(527L)).thenReturn(true);
        when(repo.findById(527L)).thenReturn(Optional.of(BookMetadataEntity.builder().bookId(527L).build()));
        picked();

        service.match(527L, "hardcover:1464466");

        InOrder order = inOrder(catalog, txManager, repo);
        order.verify(catalog).book("hardcover:1464466");
        order.verify(txManager).getTransaction(any());
        order.verify(repo).findById(527L);
        order.verify(txManager).commit(any());
    }

    @Test
    void aMissingBookOrABadIdCostsNoHardcoverRequest() {
        when(repo.existsById(1L)).thenReturn(false);
        assertThatThrownBy(() -> service.match(1L, "hardcover:5")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.match(527L, "B00ASIN")).isInstanceOf(ResponseStatusException.class);
        verify(catalog, never()).book(anyString());
        verifyNoInteractions(txManager);
    }
}
