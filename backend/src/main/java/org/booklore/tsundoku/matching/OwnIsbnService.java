package org.booklore.tsundoku.matching;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.BookMetadata;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.repository.BookRepository;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Tsundoku: gives books already in a library the ISBN their own pages print (hl-67n.34). New books
 * get it when their files are read; this is for the ones read before. Locked ISBNs are left alone.
 *
 * <p>Reading the files takes seconds for a few hundred books, so it happens with no transaction
 * open (the pool has 5 connections): one short read to list the books, the files, then one short
 * write that checks each book is still as it was listed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OwnIsbnService {

    private final BookRepository bookRepository;
    private final TransactionTemplate tx;
    private final LocalLibrary localLibrary;

    public record Change(Long bookId, String title, String oldIsbn13, String newIsbn13, String oldIsbn10, String newIsbn10) {
    }

    private record Candidate(Long bookId, String title, String isbn13, String isbn10, boolean isbn10Locked, Path epub) {
    }

    public List<Change> preview(Long libraryId) {
        return plan(libraryId);
    }

    public List<Change> apply(Long libraryId) {
        List<Change> planned = plan(libraryId);
        List<Change> applied = tx.execute(status -> {
            Map<Long, BookEntity> books = bookRepository.findAllById(planned.stream().map(Change::bookId).toList()).stream()
                    .collect(Collectors.toMap(BookEntity::getId, Function.identity()));
            List<Change> done = new ArrayList<>();
            for (Change c : planned) {
                BookEntity b = books.get(c.bookId());
                BookMetadataEntity m = b == null ? null : b.getMetadata();
                // skip a book someone edited or locked since it was listed
                if (m == null || Boolean.TRUE.equals(m.getIsbn13Locked())
                        || !Objects.equals(m.getIsbn13(), c.oldIsbn13()) || !Objects.equals(m.getIsbn10(), c.oldIsbn10())) {
                    continue;
                }
                m.setIsbn13(c.newIsbn13());
                if (!Boolean.TRUE.equals(m.getIsbn10Locked())) {
                    m.setIsbn10(c.newIsbn10());
                }
                done.add(c);
            }
            return done;
        });
        if (!applied.isEmpty()) {
            localLibrary.invalidate(); // ownership is matched by ISBN among other things
        }
        log.info("Tsundoku: set the ISBN the book prints for itself on {} book(s) in library {}", applied.size(), libraryId);
        return applied;
    }

    private List<Change> plan(Long libraryId) {
        List<Candidate> candidates = tx.execute(status -> {
            status.setRollbackOnly();
            List<Candidate> out = new ArrayList<>();
            for (BookEntity b : bookRepository.findAllWithMetadataByLibraryId(libraryId)) {
                BookMetadataEntity m = b.getMetadata();
                if (m == null || Boolean.TRUE.equals(b.getDeleted()) || Boolean.TRUE.equals(m.getIsbn13Locked())) {
                    continue;
                }
                OwnIsbn.epubOf(b).ifPresent(p -> out.add(new Candidate(b.getId(), m.getTitle(), m.getIsbn13(), m.getIsbn10(),
                        Boolean.TRUE.equals(m.getIsbn10Locked()), p)));
            }
            return out;
        });
        List<Change> changes = new ArrayList<>();
        for (Candidate c : candidates) {
            OwnIsbn.of(c.epub()).flatMap(own -> change(c, own)).ifPresent(changes::add);
        }
        changes.sort(Comparator.comparing(Change::title, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return changes;
    }

    static Optional<Change> change(Candidate c, FrontMatter.Isbn own) {
        BookMetadata after = OwnIsbn.apply(BookMetadata.builder().isbn13(c.isbn13()).isbn10(c.isbn10())
                .isbn10Locked(c.isbn10Locked()).build(), own);
        if (Objects.equals(after.getIsbn13(), c.isbn13()) && Objects.equals(after.getIsbn10(), c.isbn10())) {
            return Optional.empty();
        }
        return Optional.of(new Change(c.bookId(), c.title(), c.isbn13(), after.getIsbn13(), c.isbn10(), after.getIsbn10()));
    }

    /** For tests. */
    static Optional<Change> change(Long bookId, String title, String isbn13, String isbn10, boolean isbn10Locked, FrontMatter.Isbn own) {
        return change(new Candidate(bookId, title, isbn13, isbn10, isbn10Locked, null), own);
    }
}
