package org.booklore.tsundoku.matching;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.BookMetadata;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.service.metadata.extractor.MetadataExtractorFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What the book's own file says it is: the title and authors its publisher or Calibre embedded
 * (hl-67n.45). A metadata fetch compares a match with the database record, but once a wrong match
 * has been saved the record agrees with the next wrong match too: Eddie Izzard's memoir "Believe
 * Me" kept Tahereh Mafi as an extra author, so a later fetch matched another Mafi book. The file
 * never changes, so a match must also fit it.
 * <p>
 * Only ebook formats count. PDF metadata is often "Microsoft Word - draft.docx" by "Administrator",
 * and an audiobook's artist tag is as often the narrator as the author.
 */
@Slf4j
public record FileIdentity(String title, List<String> authors) {

    /** Ebook formats in the order their embedded metadata is trusted. */
    private static final List<BookFileType> TRUSTED = List.of(BookFileType.EPUB, BookFileType.AZW3, BookFileType.MOBI, BookFileType.FB2);

    public FileIdentity {
        authors = authors == null ? List.of() : List.copyOf(authors);
    }

    /** The identity of the book's best ebook file, or null when it has none or the file cannot be read. */
    public static FileIdentity of(BookEntity book, MetadataExtractorFactory extractors) {
        if (book == null || extractors == null) {
            return null;
        }
        Optional<BookFileEntity> file = trustedFile(book);
        if (file.isEmpty()) {
            return null;
        }
        try {
            Path path = file.get().getFullFilePath();
            if (path == null || !Files.isRegularFile(path)) {
                return null;
            }
            BookMetadata m = extractors.extractMetadata(file.get().getBookType(), path.toFile());
            return m == null ? null : new FileIdentity(m.getTitle(), m.getAuthors());
        } catch (Exception e) { // a broken file must not stop the fetch; it only loses this check
            log.debug("No file identity for book {}: {}", book.getId(), e.toString());
            return null;
        }
    }

    static Optional<BookFileEntity> trustedFile(BookEntity book) {
        if (book.getBookFiles() == null) {
            return Optional.empty();
        }
        return book.getBookFiles().stream()
                .filter(f -> f.getBookType() != null && TRUSTED.contains(f.getBookType()))
                .min(Comparator.<BookFileEntity>comparingInt(f -> TRUSTED.indexOf(f.getBookType()))
                        .thenComparing(BookFileEntity::getId, Comparator.nullsLast(Comparator.naturalOrder())));
    }

    /**
     * Why {@code fetched} cannot be this file's book, or null when nothing speaks against it. Authors
     * must share a surname when the file names any; a book about the file's book (summary, guide)
     * is refused even when the database title was already replaced by the guide's.
     */
    public String conflictWith(BookMetadata fetched) {
        if (fetched == null) {
            return null;
        }
        if (title != null && !title.isBlank() && MatchCheck.isCompanionTo(title, fetched.getTitle(), fetched.getSubtitle())) {
            return "a book about the file's book (summary, guide...)";
        }
        if (!MatchCheck.authorsAgree(authors, fetched.getAuthors())) {
            return "no author in common with the book file";
        }
        return null;
    }
}
