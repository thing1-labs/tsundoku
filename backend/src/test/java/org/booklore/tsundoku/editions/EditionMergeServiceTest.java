package org.booklore.tsundoku.editions;

import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.model.entity.UserBookProgressEntity;
import org.booklore.model.enums.ReadStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class EditionMergeServiceTest {

    private static UserBookProgressEntity progress(ReadStatus s, Instant modified, Integer rating) {
        UserBookProgressEntity p = new UserBookProgressEntity();
        p.setReadStatus(s);
        p.setReadStatusModifiedTime(modified);
        p.setPersonalRating(rating);
        return p;
    }

    @Test
    void listenedAudiobookMarksUnreadEbookAsRead() {
        UserBookProgressEntity ebook = progress(ReadStatus.UNREAD, null, null);
        UserBookProgressEntity audio = progress(ReadStatus.READ, Instant.parse("2026-10-01T00:00:00Z"), 5);
        audio.setDateFinished(Instant.parse("2026-10-01T00:00:00Z"));
        EditionMergeService.mergeInto(ebook, audio);
        assertThat(ebook.getReadStatus()).isEqualTo(ReadStatus.READ);
        assertThat(ebook.getDateFinished()).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));
        assertThat(ebook.getPersonalRating()).isEqualTo(5);
    }

    @Test
    void mostRecentRealStatusWins() {
        UserBookProgressEntity ebook = progress(ReadStatus.READING, Instant.parse("2026-11-01T00:00:00Z"), 4);
        UserBookProgressEntity audio = progress(ReadStatus.READ, Instant.parse("2026-10-01T00:00:00Z"), 2);
        EditionMergeService.mergeInto(ebook, audio);
        assertThat(ebook.getReadStatus()).isEqualTo(ReadStatus.READING);
        assertThat(ebook.getPersonalRating()).isEqualTo(4);
    }

    @Test
    void unsetAudiobookStatusChangesNothing() {
        UserBookProgressEntity ebook = progress(ReadStatus.READ, null, null);
        EditionMergeService.mergeInto(ebook, progress(ReadStatus.UNSET, Instant.now(), null));
        assertThat(ebook.getReadStatus()).isEqualTo(ReadStatus.READ);
    }

    @Test
    void metadataGapsAreFilledButLockedAndExistingFieldsKept() {
        BookMetadataEntity target = new BookMetadataEntity();
        target.setAudibleId("KEEP");
        target.setAbridgedLocked(true);
        BookMetadataEntity source = new BookMetadataEntity();
        source.setNarrator("Heath Miller");
        source.setAudibleId("B0OTHER");
        source.setAbridged(false);
        source.setAudibleRating(4.7);
        EditionMergeService.fillMetadataGaps(target, source);
        assertThat(target.getNarrator()).isEqualTo("Heath Miller");
        assertThat(target.getAudibleId()).isEqualTo("KEEP");
        assertThat(target.getAbridged()).isNull();
        assertThat(target.getAudibleRating()).isEqualTo(4.7);
    }
}
