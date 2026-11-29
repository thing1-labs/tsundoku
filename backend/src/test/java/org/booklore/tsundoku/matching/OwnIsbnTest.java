package org.booklore.tsundoku.matching;

import org.booklore.model.dto.BookMetadata;
import org.booklore.tsundoku.matching.FrontMatter.Isbn;
import org.booklore.tsundoku.matching.FrontMatter.Kind;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OwnIsbnTest {

    private static final Isbn EBOOK = new Isbn("9780553897845", Kind.EBOOK);

    @Test
    void theBooksOwnEbookIsbnReplacesThePrintEditions() {
        BookMetadata print = BookMetadata.builder().isbn13("9780553593716").isbn10("0553593714").build();

        BookMetadata out = OwnIsbn.apply(print, EBOOK);

        assertThat(out.getIsbn13()).isEqualTo(EBOOK.isbn13());
        assertThat(out.getIsbn10()).isNull(); // it named the print edition too
    }

    @Test
    void anUnlabelledIsbnOnlyFillsAnEmptyField() {
        // Tooth and Claw prints only the hardcover's ISBN; the record already had the Tor ebook's (dev, 11-28)
        Isbn printedOnly = new Isbn("9780765319517", Kind.UNKNOWN);
        BookMetadata ebook = BookMetadata.builder().isbn13("9781429954686").build();
        BookMetadata empty = BookMetadata.builder().build();

        assertThat(OwnIsbn.apply(ebook, printedOnly)).isSameAs(ebook);
        assertThat(OwnIsbn.wins(ebook, printedOnly)).isFalse();
        assertThat(OwnIsbn.apply(empty, printedOnly).getIsbn13()).isEqualTo("9780765319517");
        assertThat(OwnIsbn.apply(BookMetadata.builder().isbn10("0671750811").build(), printedOnly).getIsbn13()).isNull();
    }

    @Test
    void aMatchingIsbn10Stays() {
        BookMetadata m = BookMetadata.builder().isbn10("0553103547").build();

        assertThat(OwnIsbn.apply(m, new Isbn("9780553103540", Kind.EBOOK)).getIsbn10()).isEqualTo("0553103547");
    }

    @Test
    void lockedIsbnsAreTheUsersChoice() {
        BookMetadata locked13 = BookMetadata.builder().isbn13("9780553593716").isbn13Locked(true).build();
        BookMetadata locked10 = BookMetadata.builder().isbn13("9780553593716").isbn10("0553593714").isbn10Locked(true).build();

        assertThat(OwnIsbn.apply(locked13, EBOOK)).isSameAs(locked13);
        assertThat(OwnIsbn.wins(locked13, EBOOK)).isFalse();
        assertThat(OwnIsbn.apply(locked10, EBOOK)).extracting(BookMetadata::getIsbn13, BookMetadata::getIsbn10)
                .containsExactly(EBOOK.isbn13(), "0553593714");
    }

    @Test
    void nothingChangesWhenItIsAlreadyThere() {
        BookMetadata m = BookMetadata.builder().isbn13(EBOOK.isbn13()).build();

        assertThat(OwnIsbn.apply(m, EBOOK)).isSameAs(m);
        assertThat(OwnIsbn.wins(m, EBOOK)).isTrue();
    }

    @Test
    void theCleanUpListsOnlyRealChanges() {
        assertThat(OwnIsbnService.change(1L, "A Game of Thrones", "9780553593716", null, false, EBOOK))
                .hasValueSatisfying(c -> assertThat(c.newIsbn13()).isEqualTo(EBOOK.isbn13()));
        assertThat(OwnIsbnService.change(1L, "A Game of Thrones", EBOOK.isbn13(), null, false, EBOOK)).isEmpty();
        assertThat(OwnIsbnService.change(1L, "A Game of Thrones", null, "0553593714", true, EBOOK))
                .hasValueSatisfying(c -> assertThat(c.newIsbn10()).isEqualTo("0553593714"));
        assertThat(OwnIsbnService.change(1L, "Tooth and Claw", "9781429954686", null, false, new Isbn("9780765319517", Kind.UNKNOWN)))
                .isEmpty();
    }
}
