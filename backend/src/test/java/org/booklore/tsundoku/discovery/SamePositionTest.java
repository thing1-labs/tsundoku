package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.discovery.DiscoveryDtos.BookView;
import org.booklore.tsundoku.discovery.DiscoveryDtos.Entry;
import org.booklore.tsundoku.discovery.DiscoveryDtos.Group;
import org.booklore.tsundoku.discovery.DiscoveryDtos.MyWant;
import org.booklore.tsundoku.wants.WantDtos.OwnedView;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SamePositionTest {

    private static BookView book(int id, String title, int readers) {
        return new BookView(new Catalog.Book("hardcover:" + id, title, null, null, null, null, null, readers,
                List.of(), List.of(new Catalog.SeriesRef("hardcover:1859", "Laundry Files", null)), false, null, null, List.of(), null),
                null, null, 0);
    }

    private static BookView owned(BookView v, long bookId) {
        return new BookView(v.book(), new OwnedView(List.of(bookId), Set.of("EBOOK")), v.want(), v.openRequests());
    }

    private static List<Entry> collapse(List<Entry> entries) {
        return SamePosition.collapse(entries, Entry::position, Entry::book, (e, v) -> new Entry(e.position(), v));
    }

    private static List<String> titles(List<Entry> entries) {
        return entries.stream().map(e -> e.book().book().title()).toList();
    }

    @Test
    void foldsDuplicateRecordsAndTranslationsIntoTheMostReadOne() {
        List<Entry> out = collapse(List.of(
                new Entry(1f, book(21233, "The Atrocity Archives", 912)),
                new Entry(2f, book(332340, "The Jennifer Morgue", 399)),
                new Entry(2f, book(1977342, "The Jennifer Morgue", 11)),
                new Entry(2f, book(1944543, "Дженнифер Морг", 0)),
                new Entry(2.5f, book(460866, "Down on the Farm", 142))));

        assertThat(titles(out)).containsExactly("The Atrocity Archives", "The Jennifer Morgue", "Down on the Farm");
        assertThat(out.get(1).book().book().id()).isEqualTo("hardcover:332340");
    }

    @Test
    void theSurvivorKeepsTheOwnershipOfWhatWasFoldedIn() {
        List<Entry> out = collapse(List.of(
                new Entry(2f, owned(book(1977342, "The Jennifer Morgue", 11), 77L)),
                new Entry(2f, book(332340, "The Jennifer Morgue", 399))));

        assertThat(out).hasSize(1);
        assertThat(out.getFirst().book().book().id()).isEqualTo("hardcover:332340");
        assertThat(out.getFirst().book().owned().bookIds()).containsExactly(77L);
    }

    @Test
    void twoRealBooksAtOneNumberBothStay() {
        List<Entry> out = collapse(List.of(
                new Entry(3f, book(1, "The Rhesus Chart", 300)),
                new Entry(3f, book(2, "Overtime", 250)),
                new Entry(null, book(3, "Odd One", 0)),
                new Entry(null, book(4, "Other Odd One", 0))));

        assertThat(out).hasSize(4);
    }

    @Test
    void anEntrySomeoneWantsStaysVisible() {
        BookView wanted = book(1944543, "Дженнифер Морг", 0);
        wanted = new BookView(wanted.book(), null, new MyWant(1, "WANTED", "ANY", null), 0);

        List<Entry> out = collapse(List.of(new Entry(2f, book(332340, "The Jennifer Morgue", 399)), new Entry(2f, wanted)));

        assertThat(out).hasSize(2);
    }

    @Test
    void obscureSeriesAreNotJudgedOnReaderCounts() {
        List<Entry> out = collapse(List.of(new Entry(1f, book(1, "First Thing", 3)), new Entry(1f, book(2, "Another Thing", 0))));

        assertThat(out).hasSize(2);
    }

    @Test
    void authorPageSeriesGroupsFoldTheSameWay() {
        var laundry = new Catalog.SeriesRef("hardcover:1859", "Laundry Files", 2f);
        List<Group> groups = DiscoveryService.group(List.of(
                DiscoveryGroupingTest.v("The Jennifer Morgue", 399, 2006, laundry),
                DiscoveryGroupingTest.v("Дженнифер Морг", 0, 2011, laundry)));

        assertThat(groups.getFirst().books()).extracting(b -> b.book().title()).containsExactly("The Jennifer Morgue");
    }

    private static BookView hyperion(int id, String title, int readers) {
        return new BookView(new Catalog.Book("hardcover:" + id, title, null, null, null, null, null, readers,
                List.of(), List.of(new Catalog.SeriesRef("hardcover:5", "Hyperion Cantos", null)), false, null, null, List.of(), null),
                null, null, 0);
    }

    private static List<Entry> foldSplit(List<Entry> entries) {
        return SamePosition.foldSplitVolumes(entries, Entry::position, Entry::book, (e, v) -> new Entry(e.position(), v));
    }

    @Test
    void translationsSplitIntoVolumesFoldIntoTheBookTheyTranslate() {
        // Hyperion Cantos as Hardcover had it on 2026-11-21 (series report, hl-67n.28)
        List<Entry> out = foldSplit(List.of(
                new Entry(1f, hyperion(1, "Hyperion", 6827)),
                new Entry(2f, hyperion(2, "The Fall of Hyperion", 2381)),
                new Entry(2.2f, owned(hyperion(3, "La Chute d'Hypérion 2", 12), 91L)),
                new Entry(3f, hyperion(4, "Endymion", 1414)),
                new Entry(3.1f, hyperion(5, "Endymion 1", 8)),
                new Entry(3.2f, hyperion(6, "Il risveglio di Endymion", 0)),
                new Entry(4f, hyperion(7, "The Rise of Endymion", 1281)),
                new Entry(4.1f, hyperion(8, "L'Éveil d'Endymion 1", 12)),
                new Entry(4.5f, hyperion(9, "Orphans of the Helix", 135))));

        assertThat(titles(out)).containsExactly("Hyperion", "The Fall of Hyperion", "Endymion", "The Rise of Endymion",
                "Orphans of the Helix");
        assertThat(out.get(1).book().owned().bookIds()).containsExactly(91L);
    }

    @Test
    void aNovellaAtADecimalStaysEvenWhenLittleRead() {
        List<Entry> out = foldSplit(List.of(
                new Entry(2f, book(332340, "The Jennifer Morgue", 399)),
                new Entry(2.5f, book(460866, "Down on the Farm", 14)),
                new Entry(2.9f, book(2, "Equoid", 154))));

        assertThat(out).hasSize(3);
    }

    private static BookView asoiaf(int id, String title, int readers) {
        return new BookView(new Catalog.Book("hardcover:" + id, title, null, null, null, null, null, readers,
                List.of(), List.of(new Catalog.SeriesRef("hardcover:981", "A Song of Ice and Fire", null)), false, null, null, List.of(), null),
                null, null, 0);
    }

    @Test
    void translationsWithNoWordInCommonFoldWhenAlmostNobodyReadsThem() {
        // A Song of Ice and Fire as dev showed it on 2026-11-28, after collapse()
        List<Entry> out = foldSplit(List.of(
                new Entry(0.5f, asoiaf(663970, "The World of Ice and Fire", 660)),
                new Entry(1f, asoiaf(644, "A Game of Thrones", 11204)),
                new Entry(1.1f, owned(asoiaf(917169, "Le trône de fer", 21), 81L)),
                new Entry(1.2f, asoiaf(374442, "Le Donjon Rouge", 11)),
                new Entry(2f, asoiaf(427374, "A Clash of Kings", 6640)),
                new Entry(2.1f, asoiaf(917156, "La bataille des rois", 11)),
                new Entry(3f, asoiaf(236, "A Storm of Swords", 5819)),
                new Entry(3.3f, asoiaf(2642737, "Il Trono di Spade - VII. Il portale delle tenebre", 6)),
                new Entry(4f, asoiaf(377011, "A Feast for Crows", 5518)),
                new Entry(5f, asoiaf(144636, "A Dance with Dragons", 5193)),
                new Entry(5.3f, asoiaf(945216, "Il Trono di Spade - XII. La danza dei draghi", 11)),
                new Entry(6f, asoiaf(427817, "The Winds of Winter", 1273)),
                new Entry(null, asoiaf(3082287, "A Storm of Swords: Steel and Snow", 5)),
                new Entry(null, asoiaf(3089330, "Buz ve Ateşin Dünyası", 4))));

        assertThat(titles(out)).containsExactly("The World of Ice and Fire", "A Game of Thrones", "A Clash of Kings",
                "A Storm of Swords", "A Feast for Crows", "A Dance with Dragons", "The Winds of Winter");
        assertThat(out.get(1).book().owned().bookIds()).containsExactly(81L);
    }

    @Test
    void anUnnumberedEntryTheLibraryHasStays() {
        List<Entry> out = foldSplit(List.of(
                new Entry(1f, asoiaf(644, "A Game of Thrones", 11204)),
                new Entry(null, owned(asoiaf(3089330, "Buz ve Ateşin Dünyası", 4), 7L))));

        assertThat(titles(out)).containsExactly("A Game of Thrones", "Buz ve Ateşin Dünyası");
    }
}
