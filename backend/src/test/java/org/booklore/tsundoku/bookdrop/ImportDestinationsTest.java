package org.booklore.tsundoku.bookdrop;

import org.booklore.tsundoku.bookdrop.ImportDestinations.Destination;
import org.booklore.tsundoku.bookdrop.ImportDestinations.Folder;
import org.booklore.tsundoku.bookdrop.ImportDestinations.Why;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ImportDestinationsTest {

    private static final long MAIN = 1;
    private static final long OTHER = 2;
    // Main: ebooks in 10, audiobooks in 11. Other: one folder.
    private static final List<Folder> FOLDERS = List.of(
            new Folder(MAIN, 10, 900, 0), new Folder(MAIN, 11, 0, 30), new Folder(OTHER, 20, 5, 5));

    @Test
    void aFileNobodyRequestedGoesToTheMainLibraryFolderForItsFormat() {
        assertThat(ImportDestinations.choose(List.of(), MAIN, true, FOLDERS)).isEqualTo(new Destination(MAIN, 11L, Why.MAIN));
        assertThat(ImportDestinations.choose(List.of(), MAIN, false, FOLDERS)).isEqualTo(new Destination(MAIN, 10L, Why.MAIN));
    }

    @Test
    void aRequestGoesToTheLibraryItsRequesterChose() {
        assertThat(ImportDestinations.choose(List.of(Optional.of(OTHER)), MAIN, true, FOLDERS))
                .isEqualTo(new Destination(OTHER, 20L, Why.REQUESTED));
        assertThat(ImportDestinations.choose(List.of(Optional.of(OTHER), Optional.of(OTHER)), MAIN, false, FOLDERS).libraryId())
                .isEqualTo(OTHER);
    }

    @Test
    void requestersWhoChoseNothingOrDisagreeGetTheMainLibrary() {
        assertThat(ImportDestinations.choose(List.of(Optional.empty()), MAIN, false, FOLDERS).why()).isEqualTo(Why.MAIN);
        assertThat(ImportDestinations.choose(List.of(Optional.of(OTHER), Optional.empty()), MAIN, false, FOLDERS).libraryId()).isEqualTo(MAIN);
        assertThat(ImportDestinations.choose(List.of(Optional.of(MAIN)), MAIN, false, FOLDERS).why()).isEqualTo(Why.MAIN);
    }

    @Test
    void severalFoldersWithNoneHoldingTheFormatLeaveTheChoiceToAPerson() {
        List<Folder> empty = List.of(new Folder(MAIN, 10, 0, 0), new Folder(MAIN, 11, 0, 0));
        assertThat(ImportDestinations.choose(List.of(), MAIN, true, empty).pathId()).isNull();
    }

    @Test
    void aTieGoesToTheFolderWithLessOfTheOtherFormat() {
        List<Folder> mixed = List.of(new Folder(MAIN, 10, 50, 3), new Folder(MAIN, 11, 0, 3));
        assertThat(ImportDestinations.choose(List.of(), MAIN, true, mixed).pathId()).isEqualTo(11L);
    }
}
