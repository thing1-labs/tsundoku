package org.booklore.tsundoku.editions;

import org.booklore.exception.APIException;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.repository.BookRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The "Combine editions" suggestion list and the "not the same book" answer (hl-67n.24 coverage). */
@ExtendWith(MockitoExtension.class)
class EditionSuggestionServiceTest {

    @Mock private BookRepository bookRepository;
    @Mock private EditionDismissalRepository dismissalRepository;

    private EditionSuggestionService service;
    private long nextFileId = 100;

    @BeforeEach
    void setUp() {
        service = new EditionSuggestionService(bookRepository, dismissalRepository);
    }

    private BookFileEntity file(BookFileType type, boolean bookFormat) {
        return BookFileEntity.builder().id(nextFileId++).bookType(type).isBookFormat(bookFormat).build();
    }

    private static BookMetadataEntity metadata(String title, String... authors) {
        BookMetadataEntity m = new BookMetadataEntity();
        m.setTitle(title);
        List<AuthorEntity> list = new ArrayList<>();
        for (String a : authors) {
            AuthorEntity e = new AuthorEntity();
            e.setName(a);
            list.add(e);
        }
        m.setAuthors(list);
        return m;
    }

    private static BookEntity book(long id, BookMetadataEntity m, BookFileEntity... files) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setMetadata(m);
        b.setBookFiles(new HashSet<>(List.of(files)));
        return b;
    }

    @Test
    void ebookAndAudiobookOfTheSameWorkAreSuggestedWithBothSidesFilledIn() {
        BookMetadataEntity audioMeta = metadata("Unsouled", "Will Wight");
        audioMeta.setNarrator("Travis Baldree");
        BookEntity audio = book(1, audioMeta, file(BookFileType.AUDIOBOOK, true));
        // A cover image next to the epub is not a book format and must not show up as one.
        BookEntity ebook = book(2, metadata("Unsouled", "Will Wight"),
                file(BookFileType.EPUB, true), file(BookFileType.PDF, false));
        when(bookRepository.findAllWithMetadataByLibraryIds(List.of(5L))).thenReturn(List.of(audio, ebook));
        when(dismissalRepository.findAll()).thenReturn(List.of());

        List<EditionDtos.EditionSuggestion> s = service.suggestions(5L);

        assertThat(s).singleElement().satisfies(x -> {
            assertThat(x.audiobook().id()).isEqualTo(1L);
            assertThat(x.audiobook().formats()).containsExactly("AUDIOBOOK");
            assertThat(x.audiobook().narrator()).isEqualTo("Travis Baldree");
            assertThat(x.ebook().id()).isEqualTo(2L);
            assertThat(x.ebook().formats()).containsExactly("EPUB");
            assertThat(x.ebook().authors()).containsExactly("Will Wight");
        });
    }

    @Test
    void aPairSomeoneDismissedIsNotSuggestedAgain() {
        BookEntity audio = book(1, metadata("Unsouled", "Will Wight"), file(BookFileType.AUDIOBOOK, true));
        BookEntity ebook = book(2, metadata("Unsouled", "Will Wight"), file(BookFileType.EPUB, true));
        when(bookRepository.findAllWithMetadataByLibraryIds(List.of(5L))).thenReturn(List.of(audio, ebook));
        when(dismissalRepository.findAll())
                .thenReturn(List.of(EditionDismissalEntity.builder().bookLowId(1L).bookHighId(2L).build()));

        assertThat(service.suggestions(5L)).isEmpty();
    }

    @Test
    void aBookWithoutMetadataStillBecomesACandidateFromItsFiles() {
        EditionCandidate c = EditionSuggestionService.toCandidate(book(3, null, file(BookFileType.AUDIOBOOK, true)));

        assertThat(c.id()).isEqualTo(3L);
        assertThat(c.title()).isNull();
        assertThat(c.authors()).isEmpty();
        assertThat(c.hasAudio()).isTrue();
        assertThat(c.hasText()).isFalse();
    }

    @Test
    void candidateTakesBothIsbnsAndSkipsAuthorsWithoutAName() {
        BookMetadataEntity m = metadata("Unsouled", "Will Wight");
        m.getAuthors().add(new AuthorEntity()); // a half-imported author row with no name
        m.setIsbn13("9780989671767");
        m.setIsbn10("0989671763");
        m.setSeriesName("Cradle");
        m.setSeriesNumber(1f);
        m.setHardcoverBookId("123");

        EditionCandidate c = EditionSuggestionService.toCandidate(book(4, m, file(BookFileType.EPUB, true)));

        assertThat(c.authors()).containsExactly("Will Wight");
        assertThat(c.isbns()).containsExactlyInAnyOrder("9780989671767", "0989671763");
        assertThat(c.seriesName()).isEqualTo("Cradle");
        assertThat(c.seriesNumber()).isEqualTo(1f);
        assertThat(c.hardcoverBookId()).isEqualTo("123");
        assertThat(c.hasText()).isTrue();
        assertThat(c.hasAudio()).isFalse();
    }

    @Test
    void noFilesAtAllMeansNeitherAudioNorText() {
        BookEntity b = book(6, metadata("Unsouled"));
        b.setBookFiles(null);
        EditionCandidate c = EditionSuggestionService.toCandidate(b);
        assertThat(c.hasAudio()).isFalse();
        assertThat(c.hasText()).isFalse();
    }

    @Test
    void dismissStoresThePairLowIdFirstWhicheverWayItArrives() {
        when(bookRepository.existsById(any())).thenReturn(true);
        when(dismissalRepository.existsByBookLowIdAndBookHighId(3L, 9L)).thenReturn(false);

        service.dismiss(9L, 3L);

        ArgumentCaptor<EditionDismissalEntity> saved = ArgumentCaptor.forClass(EditionDismissalEntity.class);
        verify(dismissalRepository).save(saved.capture());
        assertThat(saved.getValue().getBookLowId()).isEqualTo(3L);
        assertThat(saved.getValue().getBookHighId()).isEqualTo(9L);
    }

    @Test
    void dismissingTheSamePairTwiceStoresItOnce() {
        when(bookRepository.existsById(any())).thenReturn(true);
        when(dismissalRepository.existsByBookLowIdAndBookHighId(3L, 9L)).thenReturn(true);

        service.dismiss(3L, 9L);

        verify(dismissalRepository, never()).save(any());
    }

    @Test
    void aBookCannotBeDismissedAgainstItself() {
        assertThatThrownBy(() -> service.dismiss(3L, 3L))
                .isInstanceOf(APIException.class)
                .hasMessageContaining("two different books");
        verifyNoInteractions(dismissalRepository);
    }

    @Test
    void dismissingAMissingBookIsNotFoundAndStoresNothing() {
        when(bookRepository.existsById(3L)).thenReturn(true);
        when(bookRepository.existsById(9L)).thenReturn(false);

        assertThatThrownBy(() -> service.dismiss(3L, 9L))
                .isInstanceOf(APIException.class)
                .satisfies(e -> assertThat(((APIException) e).getStatus()).isEqualTo(HttpStatus.NOT_FOUND))
                .hasMessageContaining("9");
        verify(dismissalRepository, never()).save(any());
    }
}
