package org.booklore.tsundoku.editions;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.discovery.LocalLibrary;
import lombok.extern.slf4j.Slf4j;
import org.booklore.exception.ApiError;
import org.booklore.model.dto.response.AttachBookFileResponse;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.model.entity.UserBookProgressEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.model.enums.ReadStatus;
import org.booklore.repository.BookRepository;
import org.booklore.service.book.BookFileAttachmentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Combines an audiobook book into an ebook book so the work shows up once, with both editions.
 * <p>
 * Nothing moves on disk: the audiobook files keep their folder (see {@link BookFileEntity#getLibraryPath()}).
 * What each user had on the audiobook book (shelves, read status, rating, bookmarks, notes, reading
 * sessions) moves to the combined book first, because the emptied audiobook book is deleted and
 * its rows would otherwise go with it. Per-file listening position is keyed by file, so it survives as is.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EditionMergeService {

    /** Tables whose rows simply follow the book (no per-book unique key that audio rows could hit). */
    private static final List<String> FOLLOW_THE_BOOK_TABLES =
            List.of("book_marks", "book_notes", "book_notes_v2", "annotations", "reading_sessions");

    private final BookRepository bookRepository;
    private final BookFileAttachmentService bookFileAttachmentService;
    private final EntityManager entityManager;
    private final LocalLibrary localLibrary;

    @Transactional
    public AttachBookFileResponse combine(Long ebookBookId, Long audiobookBookId) {
        if (ebookBookId.equals(audiobookBookId)) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Pick two different books");
        }
        BookEntity ebook = bookRepository.findByIdWithBookFiles(ebookBookId)
                .orElseThrow(() -> ApiError.BOOK_NOT_FOUND.createException(ebookBookId));
        BookEntity audiobook = bookRepository.findByIdWithBookFiles(audiobookBookId)
                .orElseThrow(() -> ApiError.BOOK_NOT_FOUND.createException(audiobookBookId));

        if (!ebook.getLibrary().getId().equals(audiobook.getLibrary().getId())) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Both books must be in the same library");
        }
        if (!hasAudio(audiobook)) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Book " + audiobookBookId + " has no audiobook files");
        }
        if (!hasText(ebook)) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Book " + ebookBookId + " has no ebook files");
        }

        fillMetadataGaps(ebook.getMetadata(), audiobook.getMetadata());
        entityManager.flush();

        moveUserData(audiobookBookId, ebookBookId);
        entityManager.flush();
        entityManager.clear();

        AttachBookFileResponse response = bookFileAttachmentService.attachBookFiles(ebookBookId, List.of(audiobookBookId), false);
        localLibrary.invalidate(); // two owned books became one with both formats
        log.info("Tsundoku: combined audiobook book {} into ebook book {}", audiobookBookId, ebookBookId);
        return response;
    }

    static boolean hasAudio(BookEntity book) {
        return book.getBookFiles().stream().anyMatch(f -> f.isBookFormat() && f.getBookType() == BookFileType.AUDIOBOOK);
    }

    static boolean hasText(BookEntity book) {
        return book.getBookFiles().stream().anyMatch(f -> f.isBookFormat() && f.getBookType() != BookFileType.AUDIOBOOK);
    }

    /** Audiobook-only details the ebook book doesn't have yet. Locked fields are left alone. */
    static void fillMetadataGaps(BookMetadataEntity target, BookMetadataEntity source) {
        if (target == null || source == null) {
            return;
        }
        if (isBlank(target.getNarrator()) && !Boolean.TRUE.equals(target.getNarratorLocked())) {
            target.setNarrator(source.getNarrator());
        }
        if (target.getAbridged() == null && !Boolean.TRUE.equals(target.getAbridgedLocked())) {
            target.setAbridged(source.getAbridged());
        }
        if (isBlank(target.getAudibleId()) && !Boolean.TRUE.equals(target.getAudibleIdLocked())) {
            target.setAudibleId(source.getAudibleId());
        }
        if (target.getAudibleRating() == null && !Boolean.TRUE.equals(target.getAudibleRatingLocked())) {
            target.setAudibleRating(source.getAudibleRating());
        }
        if (target.getAudibleReviewCount() == null && !Boolean.TRUE.equals(target.getAudibleReviewCountLocked())) {
            target.setAudibleReviewCount(source.getAudibleReviewCount());
        }
    }

    private void moveUserData(Long fromBookId, Long toBookId) {
        for (String table : FOLLOW_THE_BOOK_TABLES) {
            int n = entityManager.createNativeQuery("UPDATE " + table + " SET book_id = :to WHERE book_id = :from")
                    .setParameter("to", toBookId).setParameter("from", fromBookId).executeUpdate();
            if (n > 0) {
                log.info("Tsundoku: moved {} row(s) of {} from book {} to {}", n, table, fromBookId, toBookId);
            }
        }

        entityManager.createNativeQuery("""
                        INSERT INTO book_shelf_mapping (book_id, shelf_id)
                        SELECT :to, m.shelf_id FROM book_shelf_mapping m
                        WHERE m.book_id = :from
                          AND m.shelf_id NOT IN (SELECT t.shelf_id FROM book_shelf_mapping t WHERE t.book_id = :to)
                        """)
                .setParameter("to", toBookId).setParameter("from", fromBookId).executeUpdate();

        mergeProgress(fromBookId, toBookId);
    }

    /** One progress row per user and book: move it, or fold it into the user's row on the ebook book. */
    private void mergeProgress(Long fromBookId, Long toBookId) {
        List<UserBookProgressEntity> fromRows = entityManager.createQuery(
                        "SELECT p FROM UserBookProgressEntity p WHERE p.book.id = :b", UserBookProgressEntity.class)
                .setParameter("b", fromBookId).getResultList();
        if (fromRows.isEmpty()) {
            return;
        }
        Map<Long, UserBookProgressEntity> toRowsByUser = entityManager.createQuery(
                        "SELECT p FROM UserBookProgressEntity p WHERE p.book.id = :b", UserBookProgressEntity.class)
                .setParameter("b", toBookId).getResultList().stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), Function.identity()));
        BookEntity toBook = entityManager.getReference(BookEntity.class, toBookId);

        for (UserBookProgressEntity from : fromRows) {
            UserBookProgressEntity to = toRowsByUser.get(from.getUser().getId());
            if (to == null) {
                from.setBook(toBook);
                continue;
            }
            mergeInto(to, from);
        }
    }

    static void mergeInto(UserBookProgressEntity to, UserBookProgressEntity from) {
        if (statusWins(from, to)) {
            to.setReadStatus(from.getReadStatus());
            to.setReadStatusModifiedTime(from.getReadStatusModifiedTime());
            to.setDateFinished(Optional.ofNullable(from.getDateFinished()).orElse(to.getDateFinished()));
        } else if (to.getDateFinished() == null) {
            to.setDateFinished(from.getDateFinished());
        }
        if (to.getPersonalRating() == null) {
            to.setPersonalRating(from.getPersonalRating());
        }
        to.setLastReadTime(latest(to.getLastReadTime(), from.getLastReadTime()));
    }

    /**
     * Whether the audiobook's read status should replace the ebook's. A real status beats "unread"
     * or none; between two real ones, the one changed most recently wins.
     */
    static boolean statusWins(UserBookProgressEntity from, UserBookProgressEntity to) {
        boolean fromReal = isReal(from.getReadStatus());
        boolean toReal = isReal(to.getReadStatus());
        if (fromReal != toReal) {
            return fromReal;
        }
        if (!fromReal) {
            return false;
        }
        Instant f = from.getReadStatusModifiedTime();
        Instant t = to.getReadStatusModifiedTime();
        return f != null && (t == null || f.isAfter(t));
    }

    private static boolean isReal(ReadStatus s) {
        return s != null && s != ReadStatus.UNSET && s != ReadStatus.UNREAD;
    }

    private static Instant latest(Instant a, Instant b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
