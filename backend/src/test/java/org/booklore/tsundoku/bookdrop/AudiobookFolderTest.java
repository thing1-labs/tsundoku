package org.booklore.tsundoku.bookdrop;

import org.booklore.config.AppProperties;
import org.booklore.model.BookDropFileEvent;
import org.booklore.model.dto.settings.AppSettings;
import org.booklore.model.entity.BookdropFileEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.repository.BookdropFileRepository;
import org.booklore.service.NotificationService;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.service.bookdrop.BookdropEventHandlerService;
import org.booklore.service.bookdrop.BookdropMetadataService;
import org.booklore.service.bookdrop.BookdropMonitoringService;
import org.booklore.service.bookdrop.BookdropNotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AudiobookFolderTest {

    @TempDir
    Path bookdrop;

    private Path folder(String name, String... files) throws IOException {
        Path dir = Files.createDirectories(bookdrop.resolve(name));
        for (String file : files) {
            Path p = dir.resolve(file);
            Files.createDirectories(p.getParent());
            Files.writeString(p, "x");
        }
        return dir;
    }

    @Test
    void chaptersSideBySideAreOneAudiobook() throws IOException {
        assertThat(AudiobookFolder.is(folder("a", "01 - One.mp3", "02 - Two.mp3", "cover.jpg", "book.nfo", "art/back.jpg"))).isTrue();
        assertThat(AudiobookFolder.is(folder("b", "Book Part 1.m4b", "Book Part 2.m4b"))).isTrue();
    }

    @Test
    void anythingThatCouldBeASecondBookIsNotOneAudiobook() throws IOException {
        assertThat(AudiobookFolder.is(folder("one", "Book.m4b", "cover.jpg"))).as("a single file").isFalse();
        assertThat(AudiobookFolder.is(folder("series", "First Book.m4b", "Second Book.m4b"))).as("a series").isFalse();
        assertThat(AudiobookFolder.is(folder("mixed", "1.mp3", "2.mp3", "Book.epub"))).as("with an ebook").isFalse();
        assertThat(AudiobookFolder.is(folder("discs", "1.mp3", "2.mp3", "CD2/1.mp3"))).as("audio below").isFalse();
        assertThat(AudiobookFolder.is(folder(".copying", "1.mp3", "2.mp3"))).as("hidden").isFalse();
        assertThat(AudiobookFolder.is(bookdrop.resolve("missing"))).isFalse();
    }

    @Test
    void copyNeverTouchesAnExistingFolder() throws IOException {
        Path source = folder("src", "1.mp3", "2.mp3", "art/c.jpg");
        Path target = folder("library/Book", "keep.txt");
        assertThatThrownBy(() -> AudiobookFolder.copy(source, target)).isInstanceOf(FileAlreadyExistsException.class);
        assertThat(target.resolve("keep.txt")).exists();
        Path free = target.resolveSibling("New");
        AudiobookFolder.copy(source, free);
        assertThat(free.resolve("art/c.jpg")).exists();
        assertThat(AudiobookFolder.size(free)).isEqualTo(3);
    }

    @Test
    void deleteLeavesWhatIsNotThisAudiobook() throws IOException {
        Path gone = folder("gone", "1.mp3", "2.mp3", "art/c.jpg");
        AudiobookFolder.delete(gone);
        assertThat(gone).doesNotExist();
        Path kept = folder("kept", "1.mp3", "2.mp3", ".hidden", "3.mp3.part");
        AudiobookFolder.delete(kept);
        assertThat(kept.resolve("3.mp3.part")).exists();
        assertThat(kept.resolve("1.mp3")).doesNotExist();
    }

    @Test
    void aFolderIsAnAudiobookAndAFileIsWhatItsNameSays() throws IOException {
        assertThat(AudiobookFolder.typeOf(folder("Vol. 1", "1.mp3"))).contains(BookFileType.AUDIOBOOK);
        assertThat(AudiobookFolder.typeOf(bookdrop.resolve("a.epub"))).contains(BookFileType.EPUB);
        assertThat(AudiobookFolder.typeOf(bookdrop.resolve("a.txt"))).isEmpty();
        Path dir = folder("Book", "02.mp3", "01.mp3");
        assertThat(AudiobookFolder.representative(dir.toFile())).isEqualTo(dir.resolve("01.mp3").toFile());
    }

    @Test
    void theScanListsAnAudiobookOnceAndSkipsFoldersStillCopied() throws IOException {
        Path book = folder("Book", "1.mp3", "2.mp3");
        Path series = folder("Series", "First Book.m4b", "Second Book.m4b");
        folder(".Next.part", "1.mp3", "2.mp3");
        Files.writeString(bookdrop.resolve("loose1.mp3"), "x");
        Files.writeString(bookdrop.resolve("loose2.mp3"), "x");
        AppProperties props = mock(AppProperties.class);
        when(props.getBookdropFolder()).thenReturn(bookdrop.toString());
        BookdropEventHandlerService handler = mock(BookdropEventHandlerService.class);
        BookdropFileRepository repo = mock(BookdropFileRepository.class);
        when(repo.findAllFilePathsIn(anyList())).thenReturn(List.of());
        BookdropMonitoringService service = new BookdropMonitoringService(props, handler, repo);
        ReflectionTestUtils.setField(service, "bookdrop", bookdrop);
        service.rescanBookdropFolder();
        for (Path p : List.of(book, series.resolve("First Book.m4b"), series.resolve("Second Book.m4b"),
                bookdrop.resolve("loose1.mp3"), bookdrop.resolve("loose2.mp3"))) {
            verify(handler, timeout(5000)).enqueueFile(eq(p), eq(StandardWatchEventKinds.ENTRY_CREATE));
        }
        verify(handler, never()).enqueueFile(eq(book.resolve("1.mp3")), any());
        verify(handler, never()).enqueueFile(eq(bookdrop.resolve(".Next.part/1.mp3")), any());
    }

    private BookdropFileRepository repo;

    private BookdropEventHandlerService handler() {
        repo = mock(BookdropFileRepository.class);
        when(repo.findByFilePath(anyString())).thenReturn(Optional.empty());
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        AppProperties props = mock(AppProperties.class);
        when(props.getBookdropFolder()).thenReturn(bookdrop.toString());
        AppSettingService settings = mock(AppSettingService.class);
        when(settings.getAppSettings()).thenReturn(AppSettings.builder().build());
        return new BookdropEventHandlerService(repo, mock(NotificationService.class), mock(BookdropNotificationService.class),
                settings, mock(BookdropMetadataService.class), props);
    }

    private static BookDropFileEvent created(Path p) {
        return new BookDropFileEvent(p, StandardWatchEventKinds.ENTRY_CREATE);
    }

    @Test
    void theFolderBecomesOneItem() throws IOException {
        Path book = folder("Author - Vol. 1", "1.mp3", "2.mp3");
        handler().processFile(created(book));
        ArgumentCaptor<BookdropFileEntity> saved = ArgumentCaptor.forClass(BookdropFileEntity.class);
        verify(repo).save(saved.capture());
        assertThat(saved.getValue().getFileName()).isEqualTo("Author - Vol. 1");
        assertThat(saved.getValue().getFileSize()).isEqualTo(2);
    }

    @Test
    void aFileWhoseFolderTurnedOutToBeAnAudiobookIsNotListedByItself() throws IOException {
        Path book = folder("Book", "1.mp3", "2.mp3");
        BookdropEventHandlerService handler = handler();
        handler.processFile(created(book.resolve("1.mp3")));
        verify(repo, never()).save(any());
    }

    @Test
    void aFolderWhoseFilesAreAlreadyListedStaysAsFiles() throws IOException {
        Path book = folder("Book", "1.mp3", "2.mp3");
        BookdropEventHandlerService handler = handler();
        when(repo.existsByFilePathStartingWith(book.toAbsolutePath() + "/")).thenReturn(true);
        handler.processFile(created(book));
        verify(repo, never()).save(any());
        handler.processFile(created(book.resolve("2.mp3")));
        verify(repo).save(any());
    }
}
