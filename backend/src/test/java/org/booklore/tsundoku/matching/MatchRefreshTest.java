package org.booklore.tsundoku.matching;

import org.booklore.model.dto.Book;
import org.booklore.model.dto.BookMetadata;
import org.booklore.model.dto.request.MetadataRefreshOptions;
import org.booklore.model.enums.MetadataProvider;
import org.booklore.model.enums.MetadataReplaceMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MatchRefreshTest {

    private static Book ours(BookMetadata m) {
        return Book.builder().id(527L).metadata(m).build();
    }

    private static BookMetadata hardcover(String id, String title) {
        return BookMetadata.builder().provider(MetadataProvider.Hardcover).hardcoverBookId(id).title(title).build();
    }

    @Test
    void eachDecisionIsReportedForTheReviewPage() {
        List<String> seen = new java.util.ArrayList<>();
        MatchRefresh.Outcome outcome = new MatchRefresh.Outcome() {
            @Override
            public void accepted(Book book, BookMetadata fetched) {
                seen.add("accepted " + book.getId() + " " + fetched.getTitle());
            }

            @Override
            public void rejected(Book book, BookMetadata fetched, String reason) {
                seen.add("rejected " + book.getId() + " " + fetched.getTitle() + ": " + reason);
            }
        };
        MatchRefresh.reportTo(outcome);
        try {
            Book book = ours(BookMetadata.builder().title("This Inevitable Ruin").build());
            MatchRefresh.isPlausible(book, hardcover("446681", "Dungeon Crawler Carl"));
            MatchRefresh.isPlausible(book, hardcover("1464466", "This Inevitable Ruin"));
            MatchRefresh.isPlausible(Book.builder().metadata(BookMetadata.builder().title("x").build()).build(),
                    hardcover("1", "Unrelated")); // no book id yet (BookDrop): nothing to record
        } finally {
            MatchRefresh.stopReportingTo(outcome);
        }

        assertThat(seen).containsExactly(
                "rejected 527 Dungeon Crawler Carl: not the same title",
                "accepted 527 This Inevitable Ruin");
    }

    @Test
    void aFailingReportNeverBreaksTheFetch() {
        MatchRefresh.Outcome broken = new MatchRefresh.Outcome() {
            @Override
            public void accepted(Book book, BookMetadata fetched) {
                throw new IllegalStateException("database gone");
            }

            @Override
            public void rejected(Book book, BookMetadata fetched, String reason) {
                throw new IllegalStateException("database gone");
            }
        };
        MatchRefresh.reportTo(broken);
        try {
            Book book = ours(BookMetadata.builder().title("This Inevitable Ruin").build());
            assertThat(MatchRefresh.isPlausible(book, hardcover("1464466", "This Inevitable Ruin"))).isTrue();
            assertThat(MatchRefresh.isPlausible(book, hardcover("446681", "Dungeon Crawler Carl"))).isFalse();
        } finally {
            MatchRefresh.stopReportingTo(broken);
        }
    }

    @Test
    void aResultWithAnotherTitleIsNotUsed() {
        Book book = ours(BookMetadata.builder().title("This Inevitable Ruin").build());

        assertThat(MatchRefresh.isPlausible(book, hardcover("446681", "Dungeon Crawler Carl"))).isFalse();
        assertThat(MatchRefresh.isPlausible(book, hardcover("1464466", "This Inevitable Ruin"))).isTrue();
    }

    @Test
    void theBookFixMatchPinnedIsUsedWhateverOurTitleSays() {
        Book book = ours(BookMetadata.builder().title("tir_final_v2").hardcoverBookId("1464466").hardcoverBookIdLocked(true).build());

        assertThat(MatchRefresh.isPlausible(book, hardcover("1464466", "This Inevitable Ruin"))).isTrue();
        assertThat(MatchRefresh.isPlausible(book, hardcover("446681", "Dungeon Crawler Carl"))).isFalse();
    }

    @Test
    void overrideKeepsTheFieldSetupButReplacesAndSkipsReview() {
        MetadataRefreshOptions usual = MetadataRefreshOptions.builder().libraryId(3L).mergeCategories(true).reviewBeforeApply(true)
                .replaceMode(MetadataReplaceMode.REPLACE_MISSING).build();

        MetadataRefreshOptions o = MatchRefresh.withReplaceMode(usual, MetadataReplaceMode.REPLACE_WHEN_PROVIDED);

        assertThat(o.getReplaceMode()).isEqualTo(MetadataReplaceMode.REPLACE_WHEN_PROVIDED);
        assertThat(o.isRefreshCovers()).isTrue();
        assertThat(o.getReviewBeforeApply()).isFalse();
        assertThat(o.getFieldOptions()).isSameAs(usual.getFieldOptions());
        assertThat(o.isMergeCategories()).isTrue();
        assertThat(MatchRefresh.withReplaceMode(usual, null)).isSameAs(usual);
    }

    @Test
    void aSummaryOfOurBookIsNotUsed() {
        Book book = ours(BookMetadata.builder().title("Critical Mass").authors(List.of("Daniel Suarez")).build());
        BookMetadata summary = BookMetadata.builder().provider(MetadataProvider.GoodReads).goodreadsId("123841415")
                .title("SUMMARY OF CRITICAL MASS - A Guide To Daniel Suarez's Book").authors(List.of("Bookhabits")).build();

        assertThat(MatchRefresh.isPlausible(book, summary)).isFalse();
    }

    @Test
    void aResultByOtherAuthorsIsNotUsed() {
        Book book = ours(BookMetadata.builder().title("The Fifth Season").authors(List.of("N. K. Jemisin")).build());
        BookMetadata knockOff = BookMetadata.builder().provider(MetadataProvider.GoodReads).goodreadsId("262578019")
                .title("\"The Fifth Season\" (Broken Earth Book 1) by N. K. Jemisin").authors(List.of("Quick Reads")).build();
        BookMetadata real = BookMetadata.builder().provider(MetadataProvider.Amazon)
                .title("The Fifth Season").subtitle("The Broken Earth, Book 1").authors(List.of("N. K. Jemisin")).build();

        assertThat(MatchRefresh.isPlausible(book, knockOff)).isFalse();
        assertThat(MatchRefresh.isPlausible(book, real)).isTrue();
    }

    @Test
    void aFailingSourceIsSkippedNotFatal() {
        org.booklore.model.dto.BookMetadata ok = org.booklore.model.dto.BookMetadata.builder().title("x").build();

        assertThat(MatchRefresh.orSkip(org.booklore.model.enums.MetadataProvider.Amazon, null, () -> {
            throw new RuntimeException(new java.io.IOException("HTTP error fetching URL. Status=404, URL=[https://www.amazon.com/dp/B00728DY9W]"));
        })).isNull();
        assertThat(MatchRefresh.orSkip(org.booklore.model.enums.MetadataProvider.Amazon, null, () -> ok)).isSameAs(ok);
    }

    @Test
    void aFailureMessageNeverCarriesAQueryString() {
        String m = MatchRefresh.rootMessage(new RuntimeException(new RuntimeException("403 for https://www.googleapis.com/books/v1/volumes?q=isbn:1&key=SECRET")));

        assertThat(m).doesNotContain("SECRET").contains("googleapis.com/books/v1/volumes?…");
    }
}
