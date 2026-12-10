package org.booklore.tsundoku.metadata;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class FormatGenresTest {

    @Test
    void theFormatNamesFoundInTheLibraryAreFormatOnly() {
        for (String name : List.of("Audiobook", "Audiobooks", "ebook", "Ebooks", "epub; ebook", "AUDIOBOOK.", " Kindle Edition "))
            assertThat(FormatGenres.isFormatOnly(name)).as(name).isTrue();
    }

    @Test
    void aGenreThatAlsoNamesASubjectIsKept() {
        for (String name : List.of("Children's Audiobooks", "Classic Fantasy eBooks", "Audiobook, Fantasy/LitRPG",
                "Audiobook. LitRPG", "Science Fiction (Kindle Store)", "Comics", "Graphic Novels", "Fantasy"))
            assertThat(FormatGenres.isFormatOnly(name)).as(name).isFalse();
    }

    @Test
    void blankAndMissingNamesAreNotFormats() {
        assertThat(FormatGenres.isFormatOnly(null)).isFalse();
        assertThat(FormatGenres.isFormatOnly("  ")).isFalse();
        assertThat(FormatGenres.withoutFormats(null)).isNull();
    }

    @Test
    void withoutFormatsKeepsTheRestInOrder() {
        Set<String> genres = new LinkedHashSet<>(List.of("Fantasy", "Audiobook", "LitRPG", "Ebooks"));

        assertThat(FormatGenres.withoutFormats(genres)).containsExactly("Fantasy", "LitRPG");
    }
}
