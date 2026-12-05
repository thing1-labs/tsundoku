package org.booklore.tsundoku.integration;

import org.booklore.tsundoku.wants.WantEntity.Formats;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class NeedsTest {

    @Test
    void eachRequestedKindTheLibraryLacksIsNeeded() {
        assertThat(Needs.of(List.of(Formats.EBOOK), Set.of())).containsExactly("EBOOK");
        assertThat(Needs.of(List.of(Formats.AUDIOBOOK), Set.of("EBOOK"))).containsExactly("AUDIOBOOK");
        assertThat(Needs.of(List.of(Formats.EBOOK, Formats.AUDIOBOOK), Set.of())).containsExactly("EBOOK", "AUDIOBOOK");
    }

    @Test
    void bothIsWhicheverOfTheTwoIsStillMissing() {
        assertThat(Needs.of(List.of(Formats.BOTH), Set.of())).containsExactly("EBOOK", "AUDIOBOOK");
        assertThat(Needs.of(List.of(Formats.BOTH, Formats.ANY), Set.of("EBOOK"))).containsExactly("AUDIOBOOK");
        assertThat(Needs.of(List.of(Formats.BOTH), Set.of("EBOOK", "AUDIOBOOK"))).isEmpty();
    }

    @Test
    void eitherKindIsAnyUntilTheLibraryHasOne() {
        assertThat(Needs.of(List.of(Formats.ANY), Set.of())).containsExactly("ANY");
        assertThat(Needs.of(List.of(Formats.ANY), Set.of("AUDIOBOOK"))).isEmpty();
    }

    @Test
    void aSpecificNeedCoversAnotherRequestersAny() {
        assertThat(Needs.of(List.of(Formats.ANY, Formats.EBOOK), Set.of())).containsExactly("EBOOK");
    }

    @Test
    void aBookInALibraryTheRequesterCannotSeeIsACopyNotADownload() {
        // Jarod's example: Alice (Library A) wants it, it is in Library B
        var alice = new Needs.Request(Formats.EBOOK, Set.of());
        assertThat(Needs.toDownload(List.of(alice), Set.of("EBOOK"))).isEmpty();
        assertThat(Needs.toDownload(List.of(alice), Set.of())).containsExactly("EBOOK");
    }

    @Test
    void onlyRequestersStillWaitingCount() {
        var bobHasIt = new Needs.Request(Formats.AUDIOBOOK, Set.of("AUDIOBOOK"));
        var aliceLacksIt = new Needs.Request(Formats.EBOOK, Set.of());
        assertThat(Needs.toDownload(List.of(bobHasIt, aliceLacksIt), Set.of("AUDIOBOOK"))).containsExactly("EBOOK");
        assertThat(Needs.toDownload(List.of(bobHasIt), Set.of("AUDIOBOOK"))).isEmpty();
    }

    @Test
    void nothingIsNeededOnceTheLibraryHasWhatWasAsked() {
        assertThat(Needs.of(List.of(Formats.EBOOK), Set.of("EBOOK"))).isEmpty();
        assertThat(Needs.of(List.of(Formats.EBOOK, Formats.AUDIOBOOK), Set.of("EBOOK", "AUDIOBOOK"))).isEmpty();
    }
}
