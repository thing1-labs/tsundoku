package org.booklore.tsundoku.matching;

import org.booklore.model.dto.request.MetadataRefreshOptions;
import org.booklore.model.dto.request.MetadataRefreshOptions.FieldOptions;
import org.booklore.model.dto.request.MetadataRefreshOptions.FieldProvider;
import org.booklore.model.enums.BookFileType;
import org.booklore.model.enums.MetadataProvider;
import org.booklore.model.enums.MetadataReplaceMode;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.booklore.model.enums.MetadataProvider.Amazon;
import static org.booklore.model.enums.MetadataProvider.Audible;
import static org.booklore.model.enums.MetadataProvider.GoodReads;
import static org.booklore.model.enums.MetadataProvider.Google;
import static org.booklore.model.enums.MetadataProvider.Hardcover;

class ProviderOrderTest {

    private static FieldProvider order(MetadataProvider... p) {
        return FieldProvider.builder()
                .p1(p.length > 0 ? p[0] : null).p2(p.length > 1 ? p[1] : null)
                .p3(p.length > 2 ? p[2] : null).p4(p.length > 3 ? p[3] : null).build();
    }

    private static MetadataRefreshOptions upstreamDefault() {
        return MetadataRefreshOptions.builder().libraryId(1L).replaceMode(MetadataReplaceMode.REPLACE_MISSING)
                .fieldOptions(FieldOptions.builder()
                        .title(order(GoodReads, Google))
                        .seriesName(order(GoodReads, Google))
                        .asin(order())
                        .build())
                .build();
    }

    private static final Set<MetadataProvider> ENABLED = Set.of(Amazon, Audible, GoodReads, Hardcover);

    @Test
    void audiobooksAskAudibleFirstAndOtherBooksAmazon() {
        assertThat(ProviderOrder.preferredFor(BookFileType.AUDIOBOOK)).isEqualTo(Audible);
        for (BookFileType t : new BookFileType[]{BookFileType.EPUB, BookFileType.PDF, BookFileType.MOBI, BookFileType.AZW3, BookFileType.CBX}) {
            assertThat(ProviderOrder.preferredFor(t)).as(t.name()).isEqualTo(Amazon);
        }
        assertThat(ProviderOrder.preferredFor(null)).isNull();
    }

    @Test
    void thePreferredSourceGoesFirstAndTheConfiguredOrderFollows() {
        MetadataRefreshOptions o = ProviderOrder.forBook(upstreamDefault(), BookFileType.AUDIOBOOK, ENABLED::contains);

        FieldProvider title = o.getFieldOptions().getTitle();
        assertThat(new MetadataProvider[]{title.getP1(), title.getP2(), title.getP3(), title.getP4()})
                .containsExactly(Audible, GoodReads, Google, null);
        assertThat(o.getFieldOptions().getSeriesName().getP1()).isEqualTo(Audible);
        assertThat(o.getReplaceMode()).isEqualTo(MetadataReplaceMode.REPLACE_MISSING);
        assertThat(o.getLibraryId()).isEqualTo(1L);
    }

    @Test
    void aSourceAlreadyConfiguredMovesUpInsteadOfRepeating() {
        FieldProvider f = ProviderOrder.withFirst(order(GoodReads, Hardcover, Amazon, Google), Amazon);

        assertThat(new MetadataProvider[]{f.getP1(), f.getP2(), f.getP3(), f.getP4()})
                .containsExactly(Amazon, GoodReads, Hardcover, Google);
    }

    @Test
    void fieldsWithNoSourceStayOff() {
        MetadataRefreshOptions o = ProviderOrder.forBook(upstreamDefault(), BookFileType.EPUB, ENABLED::contains);

        assertThat(o.getFieldOptions().getAsin().getP1()).isNull();
        assertThat(o.getFieldOptions().getPublisher()).isNull();
    }

    @Test
    void aDisabledPreferredSourceChangesNothing() {
        MetadataRefreshOptions in = upstreamDefault();

        assertThat(ProviderOrder.forBook(in, BookFileType.EPUB, p -> p != Amazon)).isSameAs(in);
        assertThat(ProviderOrder.forBook(in, null, ENABLED::contains)).isSameAs(in);
    }

    @Test
    void everyFieldOptionIsCarriedOver() throws IllegalAccessException {
        FieldOptions all = new FieldOptions();
        for (Field f : FieldOptions.class.getDeclaredFields()) {
            if (f.getType() == FieldProvider.class) {
                f.setAccessible(true);
                f.set(all, order(GoodReads));
            }
        }

        FieldOptions copy = ProviderOrder.withFirst(all, Amazon);

        for (Field f : FieldOptions.class.getDeclaredFields()) {
            if (f.getType() == FieldProvider.class) {
                f.setAccessible(true);
                assertThat(((FieldProvider) f.get(copy)).getP1()).as(f.getName()).isEqualTo(Amazon);
            }
        }
    }
}
