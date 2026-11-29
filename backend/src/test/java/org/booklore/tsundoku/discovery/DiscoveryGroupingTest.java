package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.discovery.DiscoveryDtos.BookView;
import org.booklore.tsundoku.discovery.DiscoveryDtos.Group;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DiscoveryGroupingTest {

    static BookView v(String title, int users, Integer year, Catalog.SeriesRef... series) {
        return new BookView(new Catalog.Book("hardcover:" + title.hashCode(), title, null, null, null, year, null, users,
                List.of(), List.of(series), false, null, null, List.of(), null), null, null, 0);
    }

    @Test
    void groupsBySeriesInReadingOrderPopularSeriesFirstStandalonesLast() {
        var cradle = "hardcover:4968";
        var gate = "hardcover:1";
        List<Group> groups = DiscoveryService.group(List.of(
                v("Soulsmith", 1157, 2016, new Catalog.SeriesRef(cradle, "Cradle", 2f)),
                v("House of Blades", 412, 2013, new Catalog.SeriesRef(gate, "Traveler's Gate", 1f)),
                v("Threshold", 268, 2024, new Catalog.SeriesRef(cradle, "Cradle", null)),
                v("Unsouled", 2077, 2016, new Catalog.SeriesRef(cradle, "Cradle", 1f)),
                v("Overworld", 19, 2027),
                v("Gateways", 13, 2016)));
        assertThat(groups).extracting(g -> g.series() == null ? null : g.series().name())
                .containsExactly("Cradle", "Traveler's Gate", null);
        assertThat(groups.getFirst().books()).extracting(b -> b.book().title()).containsExactly("Unsouled", "Soulsmith", "Threshold");
        assertThat(groups.getLast().books()).extracting(b -> b.book().title()).containsExactly("Gateways", "Overworld");
    }

    @Test
    void aBookInTwoSeriesGoesUnderTheNumberedOne() {
        var b = v("Of Sea and Shadow", 225, 2014,
                new Catalog.SeriesRef("hardcover:2", "The Elder Empire", null),
                new Catalog.SeriesRef("hardcover:3", "The Elder Empire: Sea", 1f));
        assertThat(DiscoveryService.primarySeries(b.book())).hasValueSatisfying(s -> assertThat(s.name()).isEqualTo("The Elder Empire: Sea"));
    }

    static BookView by(String title, int users, Integer year, List<Catalog.AuthorRef> authors, Catalog.SeriesRef... series) {
        return new BookView(new Catalog.Book("hardcover:" + title.hashCode(), title, null, null, null, year, null, users,
                authors, List.of(series), false, null, null, List.of(), null), null, null, 0);
    }

    @Test
    void onAnAuthorsPageSomeoneElsesSeriesMakesNoGroup() {
        var stross = "hardcover:43";
        var me = List.of(new Catalog.AuthorRef(stross, "Charles Stross"));
        List<Group> groups = DiscoveryService.group(List.of(
                by("The Atrocity Archives", 917, 2004, me, new Catalog.SeriesRef("hardcover:1859", "Laundry Files", 1f, stross)),
                by("The Space Opera Renaissance", 14, 2006, me,
                        new Catalog.SeriesRef("hardcover:9", "Saga of the Skolian Empire", null, "hardcover:asaro")),
                by("Deathwing", 16, 1990, me, new Catalog.SeriesRef("hardcover:40", "Warhammer 40,000", null, null)),
                // a second Hardcover record for the same person still owns his series
                by("Halting State", 328, 2007, List.of(new Catalog.AuthorRef("hardcover:dup", "Charlie Stross")),
                        new Catalog.SeriesRef("hardcover:77", "Halting State", 1f, "hardcover:dup"))), stross);

        assertThat(groups).extracting(g -> g.series() == null ? null : g.series().name())
                .containsExactly("Laundry Files", "Halting State", "Warhammer 40,000", null);
        assertThat(groups.getLast().books()).extracting(b -> b.book().title()).containsExactly("The Space Opera Renaissance");
    }

    @Test
    void recordsNobodyReadsGoUnderTheirOwnFoldUnlessOwnedAskedForOrNew() {
        assertThat(DiscoveryService.rarelyRead(v("Лятото на страха", 0, 2001), 2026)).isTrue();
        assertThat(DiscoveryService.rarelyRead(v("Du bist tot", 1, null), 2026)).isTrue();
        assertThat(DiscoveryService.rarelyRead(v("Live Without A Net", 5, 1996), 2026)).isFalse();
        assertThat(DiscoveryService.rarelyRead(v("A New One", 0, 2025), 2026)).isFalse();
        BookView owned = v("Ctrl alt delete", 2, 2010);
        owned = new BookView(owned.book(), new org.booklore.tsundoku.wants.WantDtos.OwnedView(List.of(5L), java.util.Set.of("EBOOK")), null, 0);
        assertThat(DiscoveryService.rarelyRead(owned, 2026)).isFalse();
        BookView requested = new BookView(v("Monolith 007", 1, 2008).book(), null, null, 1);
        assertThat(DiscoveryService.rarelyRead(requested, 2026)).isFalse();
    }
}
