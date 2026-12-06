package org.booklore.tsundoku.authors;

import org.booklore.tsundoku.authors.AuthorDuplicateFinder.Author;
import org.booklore.tsundoku.authors.AuthorDuplicateFinder.Group;
import org.booklore.tsundoku.authors.AuthorDuplicateFinder.Pair;
import org.booklore.tsundoku.authors.AuthorDuplicateFinder.Reason;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorDuplicateFinderTest {

    private long nextId = 1;

    private Author a(String name, long books) {
        return new Author(nextId++, name, books, null);
    }

    private Author linked(String name, String hardcoverId) {
        return new Author(nextId++, name, 1, hardcoverId);
    }

    private static List<String> names(Group g) {
        return g.authors().stream().map(Author::name).toList();
    }

    private static Group only(List<Author> authors) {
        List<Group> groups = AuthorDuplicateFinder.find(authors, Set.of());
        assertThat(groups).hasSize(1);
        return groups.getFirst();
    }

    @Test
    void punctuationSpacingAndInitialsSpacingAreTheSameName() {
        for (String[] pair : new String[][]{
                {"N. K. Jemisin", "N.K. Jemisin"}, {"RJ Blain", "R.J. Blain"}, {"Scott Meyer", "Scott  Meyer"},
                {"Kiyomi Ogawa", "Kiyomi Ogawa,"}, {"Samuel D. Warren", "Samuel D Warren"}, {"Ursula K. Le Guin", "ursula k le guin"},
                {"Gabriel García Márquez", "Gabriel Garcia Marquez"}, {"P. J. O'Rourke", "P.J. O’Rourke"}}) {
            Group g = only(List.of(a(pair[0], 3), a(pair[1], 1)));
            assertThat(g.reason()).as(pair[0]).isEqualTo(Reason.SAME_NAME);
            assertThat(g.confidence()).isEqualTo(100);
        }
    }

    @Test
    void surnameFirstIsTheSamePersonTurnedAround() {
        Group g = only(List.of(a("Gene Wolfe", 38), a("Wolfe, Gene", 0)));
        assertThat(g.reason()).isEqualTo(Reason.SAME_NAME);
        assertThat(names(g)).containsExactly("Gene Wolfe", "Wolfe, Gene");
    }

    @Test
    void wordsInAnotherOrderWithoutACommaAreReordered() {
        assertThat(only(List.of(a("Liu Cixin", 2), a("Cixin Liu", 2))).reason()).isEqualTo(Reason.REORDERED);
    }

    @Test
    void aSuffixOrBracketedNoteIsAlmostCertain() {
        Group jr = only(List.of(a("L.E. Modesitt Jr.", 4), a("L. E. Modesitt", 1)));
        assertThat(jr.reason()).isEqualTo(Reason.SUFFIX);
        assertThat(only(List.of(a("Byron Preiss", 3), a("Byron (ed) Preiss", 2))).reason()).isEqualTo(Reason.SUFFIX);
        // "Martin, Jr." is not "Jr. Martin" turned around.
        assertThat(only(List.of(a("Martin, Jr.", 1), a("Martin", 1))).reason()).isEqualTo(Reason.SUFFIX);
    }

    @Test
    void aMiddleNameAddedOrDroppedIsLikely() {
        Group g = only(List.of(a("Thomas E. Sniegoski", 2), a("Thomas Sniegoski", 1)));
        assertThat(g.reason()).isEqualTo(Reason.MIDDLE_NAME);
        assertThat(g.confidence()).isEqualTo(85);
        assertThat(only(List.of(a("Jaycee Lee Dugard", 1), a("Jaycee Dugard", 1))).reason()).isEqualTo(Reason.MIDDLE_NAME);
    }

    @Test
    void initialsAgainstWholeNamesArePossible() {
        Group g = only(List.of(a("P.G. Wodehouse", 6), a("Pelham Grenville Wodehouse", 1)));
        assertThat(g.reason()).isEqualTo(Reason.INITIALS);
        assertThat(g.confidence()).isEqualTo(70);
        Group weak = only(List.of(a("Jory John", 1), a("J. Allen St. John", 1)));
        assertThat(weak.confidence()).isEqualTo(55);
    }

    @Test
    void aOneLetterTypoIsPossibleAndTwoLettersLessSo() {
        Group one = only(List.of(a("Nicole Galland", 5), a("Nichole Galland", 1)));
        assertThat(one.reason()).isEqualTo(Reason.TYPO);
        assertThat(one.confidence()).isEqualTo(65);
        assertThat(only(List.of(a("Tiernen Trevallion", 1), a("Tiernan Trevalion", 1))).confidence()).isEqualTo(50);
    }

    @Test
    void shortOrDifferentNamesAreNotSuggested() {
        assertThat(AuthorDuplicateFinder.find(List.of(a("Ann Lee", 1), a("Ann Lea", 1)), Set.of())).isEmpty();
        assertThat(AuthorDuplicateFinder.find(List.of(a("Brandon Sanderson", 1), a("Brian Sanderson", 1)), Set.of())).isEmpty();
        assertThat(AuthorDuplicateFinder.find(List.of(a("Neil Gaiman", 1), a("Terry Pratchett", 1)), Set.of())).isEmpty();
    }

    @Test
    void theHardcoverLinkDecidesWhenBothHaveOne() {
        assertThat(only(List.of(linked("Iain Banks", "hardcover:1"), linked("Iain M. Banks", "hardcover:1"))).reason())
                .isEqualTo(Reason.SAME_HARDCOVER);
        assertThat(AuthorDuplicateFinder.find(List.of(linked("Gene Wolfe", "hardcover:1"), linked("Wolfe, Gene", "hardcover:2")), Set.of()))
                .isEmpty();
    }

    @Test
    void theAuthorToKeepComesFirst() {
        Author few = a("N.K. Jemisin", 3);
        Author many = a("N. K. Jemisin", 7);
        assertThat(only(List.of(few, many)).authors()).containsExactly(many, few);

        Author untidy = a("Jemisin, N. K.", 2);
        Author tidy = a("N K Jemisin", 2);
        assertThat(only(List.of(untidy, tidy)).authors()).containsExactly(tidy, untidy);

        Author plain = a("Ann Leckie", 1);
        Author withLink = linked("Ann  Leckie", "hardcover:9");
        assertThat(only(List.of(plain, withLink)).authors()).containsExactly(withLink, plain);
    }

    @Test
    void sureMatchesJoinIntoOneGroupAtTheirWeakestLink() {
        Group g = only(List.of(a("P.G. Wodehouse", 6), a("P. G. Wodehouse", 9), a("Wodehouse, P. G.", 1)));
        assertThat(g.confidence()).isEqualTo(100);
        assertThat(names(g)).containsExactly("P. G. Wodehouse", "P.G. Wodehouse", "Wodehouse, P. G.");

        Group chained = only(List.of(a("John Jackson Miller", 4), a("John J Miller", 2), a("John J. Miller", 1)));
        assertThat(chained.confidence()).isEqualTo(85);
        assertThat(chained.authors()).hasSize(3);
    }

    @Test
    void doubtfulMatchesStayPairsAndDoNotPullOthersIntoAGroup() {
        List<Group> groups = AuthorDuplicateFinder.find(
                List.of(a("P.G. Wodehouse", 6), a("P. G. Wodehouse", 9), a("Pelham Grenville Wodehouse", 1)), Set.of());
        assertThat(groups).extracting(Group::confidence).containsExactly(100, 70);
        assertThat(groups.getFirst().authors()).hasSize(2);
        assertThat(groups.get(1).authors()).hasSize(2);
    }

    @Test
    void groupsAreListedMostCertainFirstThenByBooks() {
        List<Group> groups = AuthorDuplicateFinder.find(List.of(
                a("Nicole Galland", 5), a("Nichole Galland", 1),
                a("Thomas E. Sniegoski", 2), a("Thomas Sniegoski", 1),
                a("Dave Stewart", 42), a("Dave  Stewart", 3),
                a("Charles Stross", 12), a("Stross, Charles", 1)), Set.of());
        assertThat(groups).extracting(g -> g.authors().getFirst().name())
                .containsExactly("Dave Stewart", "Charles Stross", "Thomas E. Sniegoski", "Nicole Galland");
    }

    @Test
    void aPairTheUserSaidIsTwoPeopleIsLeftOut() {
        Author x = a("John Miller", 1);
        Author y = a("John Jackson Miller", 4);
        assertThat(AuthorDuplicateFinder.find(List.of(x, y), Set.of(Pair.of(y.id(), x.id())))).isEmpty();
    }

    @Test
    void emptyAndPunctuationOnlyNamesAreIgnored() {
        assertThat(AuthorDuplicateFinder.find(List.of(a("", 1), a("...", 1), a("  ", 1)), Set.of())).isEmpty();
    }

    @Test
    void aLargeLibraryIsQuick() {
        java.util.Random random = new java.util.Random(7);
        List<String> firsts = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            firsts.add(word(random, 4 + random.nextInt(5)));
        }
        List<Author> many = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            many.add(a(firsts.get(random.nextInt(firsts.size())) + " " + word(random, 5 + random.nextInt(6)), 1));
        }
        long start = System.nanoTime();
        AuthorDuplicateFinder.find(many, Set.of());
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(3000);
    }

    private static String word(java.util.Random random, int length) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < length; i++) {
            b.append((char) ('a' + random.nextInt(26)));
        }
        return Character.toUpperCase(b.charAt(0)) + b.substring(1);
    }
}
