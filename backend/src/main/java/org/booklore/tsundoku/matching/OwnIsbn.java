package org.booklore.tsundoku.matching;

import org.booklore.model.dto.BookMetadata;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.enums.BookFileType;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

/**
 * The ISBN a book prints for itself outranks the one in its file metadata and every online
 * source (Jarod, 11-28, hl-67n.34): the embedded and fetched ones often belong to the hardcover
 * or another edition. A locked ISBN is the user's choice and is never replaced.
 */
public final class OwnIsbn {

    private OwnIsbn() {
    }

    /** The ISBN the book's EPUB prints for itself, if it says clearly which one. */
    public static Optional<FrontMatter.Isbn> of(BookEntity book) {
        return epubOf(book).flatMap(OwnIsbn::of);
    }

    /** The book's EPUB file, if it has one (the oldest, when there are several). */
    public static Optional<Path> epubOf(BookEntity book) {
        if (book == null || book.getBookFiles() == null) {
            return Optional.empty();
        }
        return book.getBookFiles().stream()
                .filter(f -> f.getBookType() == BookFileType.EPUB)
                .min(Comparator.comparing(BookFileEntity::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(BookFileEntity::getFullFilePath);
    }

    public static Optional<FrontMatter.Isbn> of(Path epub) {
        return FrontMatter.readEpub(epub).pick();
    }

    /**
     * The metadata with the book's own ISBN in place, unless the ISBN-13 is locked. Only an ISBN the
     * page labels as the ebook replaces one already there: a page that prints a single unlabelled
     * number usually prints the hardcover's (Tooth and Claw, whose record already had the Tor
     * ebook ISBN, dev 11-28), so that one only fills an empty field. An ISBN-10 that is not the
     * same number goes when the ISBN-13 is replaced, since it names the other edition; a locked
     * one stays.
     */
    public static BookMetadata apply(BookMetadata m, FrontMatter.Isbn own) {
        if (m == null || own == null || Boolean.TRUE.equals(m.getIsbn13Locked())) {
            return m;
        }
        String isbn = own.isbn13();
        boolean hasIsbn = !blank(m.getIsbn13()) || !blank(m.getIsbn10());
        if (hasIsbn && own.kind() != FrontMatter.Kind.EBOOK) {
            return m;
        }
        boolean sameIsbn10 = m.getIsbn10() == null || Objects.equals(FrontMatter.isbn13(m.getIsbn10()), isbn);
        if (isbn.equals(m.getIsbn13()) && sameIsbn10) {
            return m;
        }
        BookMetadata.BookMetadataBuilder b = m.toBuilder().isbn13(isbn);
        if (!sameIsbn10 && !Boolean.TRUE.equals(m.getIsbn10Locked())) {
            b.isbn10(null);
        }
        return b.build();
    }

    /** True when the book's own ISBN is, or would become, its ISBN-13 (not locked to another). */
    public static boolean wins(BookMetadata m, FrontMatter.Isbn own) {
        BookMetadata after = apply(m, own);
        return after != null && own.isbn13().equals(after.getIsbn13());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
