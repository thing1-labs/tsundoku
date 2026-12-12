package org.booklore.tsundoku.publicdomain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogSearchTest {

    @Test
    void aBlankQueryMatchesEverythingInTitleOrder() {
        CatalogSearch s = CatalogSearch.of("   ");
        assertThat(s.where()).isEmpty();
        assertThat(s.whereArgs()).isEmpty();
        assertThat(s.order()).isEqualTo(" ORDER BY t.title");
    }

    @Test
    void everyWordMustMatchTitleOrAuthors() {
        CatalogSearch s = CatalogSearch.of("  Metamorphosis   KAFKA ");
        assertThat(s.where()).isEqualTo(" AND (LOWER(t.title) LIKE ? OR LOWER(t.authors) LIKE ?)".repeat(2));
        assertThat(s.whereArgs()).containsExactly("%metamorphosis%", "%metamorphosis%", "%kafka%", "%kafka%");
        assertThat(s.orderArgs()).startsWith("metamorphosis kafka", "metamorphosis kafka%");
    }

    @Test
    void likeWildcardsInTheQueryMatchOnlyThemselves() {
        assertThat(CatalogSearch.of("100%_").whereArgs()).containsExactly("%100\\%\\_%", "%100\\%\\_%");
    }

    @Test
    void repeatedAndExtraWordsAreDropped() {
        assertThat(CatalogSearch.of("a a b c d e f g h").whereArgs()).hasSize(2 * CatalogSearch.MAX_WORDS);
    }
}
