package org.booklore.tsundoku.matching;

import org.booklore.model.dto.Book;
import org.booklore.model.dto.BookMetadata;
import org.booklore.model.dto.request.FetchMetadataRequest;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.service.metadata.parser.HardcoverParser;
import org.booklore.service.metadata.parser.hardcover.GraphQLResponse;
import org.booklore.service.metadata.parser.hardcover.HardcoverBookSearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Tsundoku: Hardcover fetches use the stored (Fix Match) id and ignore ISBNs from another book. */
@ExtendWith(MockitoExtension.class)
class HardcoverMatchingTest {

    @Mock
    HardcoverBookSearchService search;
    @Mock
    AppSettingService settings;
    HardcoverParser parser;

    @BeforeEach
    void setUp() {
        parser = new HardcoverParser(search, settings);
        lenient().when(search.searchBooks(anyString())).thenReturn(List.of());
        lenient().when(search.searchBooks(anyString(), anyString())).thenReturn(List.of());
    }

    private static GraphQLResponse.BookWithEditions hcBook(int id, String title, String isbn13) {
        GraphQLResponse.BookWithEditions b = new GraphQLResponse.BookWithEditions();
        b.setId(id);
        b.setSlug(title.toLowerCase().replace(' ', '-'));
        b.setTitle(title);
        GraphQLResponse.Edition e = new GraphQLResponse.Edition();
        e.setId(id * 10);
        e.setTitle(title);
        e.setIsbn13(isbn13);
        b.setEditions(List.of(e));
        return b;
    }

    private static FetchMetadataRequest request() {
        return FetchMetadataRequest.builder().title("This Inevitable Ruin: Dungeon Crawler Carl Book 7")
                .author("Matt Dinniman").isbn("9780593820247").build();
    }

    @Test
    void ignoresAnIsbnThatBelongsToAnotherBook() {
        when(search.searchBookByIsbn(List.of("9780593820247"))).thenReturn(List.of(hcBook(446681, "Dungeon Crawler Carl", "9780593820247")));
        Book book = Book.builder().id(527L).metadata(BookMetadata.builder().title("This Inevitable Ruin").build()).build();

        List<BookMetadata> results = parser.fetchMetadata(book, request());

        assertThat(results).noneMatch(m -> "446681".equals(m.getHardcoverBookId()));
        verify(search).searchBooks(anyString(), anyString());
    }

    @Test
    void lockedStoredIdWinsOverTheIsbn() {
        when(search.searchBookByHcid(List.of(1464466))).thenReturn(List.of(hcBook(1464466, "This Inevitable Ruin", "9798344591230")));
        Book book = Book.builder().id(527L).metadata(BookMetadata.builder().title("This Inevitable Ruin")
                .hardcoverBookId("1464466").hardcoverBookIdLocked(true).build()).build();

        List<BookMetadata> results = parser.fetchMetadata(book, request());

        assertThat(results).extracting(BookMetadata::getHardcoverBookId).containsExactly("1464466");
        verify(search, never()).searchBookByIsbn(anyList());
    }

    @Test
    void unlockedStoredIdForAnotherBookIsIgnored() {
        when(search.searchBookByHcid(List.of(446681))).thenReturn(List.of(hcBook(446681, "Dungeon Crawler Carl", "9780593820247")));
        when(search.searchBookByIsbn(List.of("9780593820247"))).thenReturn(List.of(hcBook(446681, "Dungeon Crawler Carl", "9780593820247")));
        Book book = Book.builder().id(527L).metadata(BookMetadata.builder().title("This Inevitable Ruin")
                .hardcoverBookId("446681").build()).build();

        List<BookMetadata> results = parser.fetchMetadata(book, request());

        assertThat(results).noneMatch(m -> "446681".equals(m.getHardcoverBookId()));
    }
}
