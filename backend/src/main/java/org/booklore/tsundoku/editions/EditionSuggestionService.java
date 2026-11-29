package org.booklore.tsundoku.editions;

import lombok.RequiredArgsConstructor;
import org.booklore.exception.ApiError;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.model.enums.BookFileType;
import org.booklore.repository.BookRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Lists likely ebook/audiobook pairs in a library and records "not the same" answers. */
@Service
@RequiredArgsConstructor
public class EditionSuggestionService {

    private final BookRepository bookRepository;
    private final EditionDismissalRepository dismissalRepository;

    @Transactional(readOnly = true)
    public List<EditionDtos.EditionSuggestion> suggestions(Long libraryId) {
        List<BookEntity> books = bookRepository.findAllWithMetadataByLibraryIds(List.of(libraryId));
        Map<Long, BookEntity> byId = books.stream().collect(Collectors.toMap(BookEntity::getId, Function.identity()));

        Set<Set<Long>> dismissed = dismissalRepository.findAll().stream()
                .map(d -> Set.of(d.getBookLowId(), d.getBookHighId()))
                .collect(Collectors.toSet());

        List<EditionCandidate> candidates = books.stream().map(EditionSuggestionService::toCandidate).toList();
        return EditionMatcher.match(candidates, dismissed).stream()
                .map(m -> new EditionDtos.EditionSuggestion(m.confidence(), m.reasons(), m.ambiguous(),
                        toDto(byId.get(m.audiobookBookId())), toDto(byId.get(m.ebookBookId()))))
                .toList();
    }

    @Transactional
    public void dismiss(Long ebookBookId, Long audiobookBookId) {
        if (ebookBookId.equals(audiobookBookId)) {
            throw ApiError.GENERIC_BAD_REQUEST.createException("Pick two different books");
        }
        long low = Math.min(ebookBookId, audiobookBookId);
        long high = Math.max(ebookBookId, audiobookBookId);
        for (long id : new long[]{low, high}) {
            if (!bookRepository.existsById(id)) {
                throw ApiError.BOOK_NOT_FOUND.createException(id);
            }
        }
        if (!dismissalRepository.existsByBookLowIdAndBookHighId(low, high)) {
            dismissalRepository.save(EditionDismissalEntity.builder().bookLowId(low).bookHighId(high).build());
        }
    }

    static EditionCandidate toCandidate(BookEntity b) {
        BookMetadataEntity m = b.getMetadata();
        List<BookFileEntity> files = bookFiles(b);
        boolean hasAudio = files.stream().anyMatch(f -> f.getBookType() == BookFileType.AUDIOBOOK);
        boolean hasText = files.stream().anyMatch(f -> f.getBookType() != BookFileType.AUDIOBOOK);
        if (m == null) {
            return new EditionCandidate(b.getId(), null, List.of(), null, null, Set.of(), null, hasAudio, hasText);
        }
        Set<String> isbns = Stream.of(m.getIsbn13(), m.getIsbn10()).filter(Objects::nonNull).collect(Collectors.toSet());
        return new EditionCandidate(b.getId(), m.getTitle(), authorNames(m), m.getSeriesName(), m.getSeriesNumber(),
                isbns, m.getHardcoverBookId(), hasAudio, hasText);
    }

    private static EditionDtos.EditionBook toDto(BookEntity b) {
        BookMetadataEntity m = b.getMetadata();
        List<String> formats = bookFiles(b).stream()
                .map(f -> f.getBookType() == null ? "UNKNOWN" : f.getBookType().name())
                .distinct().sorted().toList();
        if (m == null) {
            return new EditionDtos.EditionBook(b.getId(), null, null, List.of(), null, null, formats, null, null);
        }
        return new EditionDtos.EditionBook(b.getId(), m.getTitle(), m.getSubtitle(), authorNames(m),
                m.getSeriesName(), m.getSeriesNumber(), formats, m.getNarrator(), m.getCoverUpdatedOn());
    }

    private static List<BookFileEntity> bookFiles(BookEntity b) {
        if (b.getBookFiles() == null) {
            return List.of();
        }
        return b.getBookFiles().stream().filter(BookFileEntity::isBookFormat).toList();
    }

    private static List<String> authorNames(BookMetadataEntity m) {
        if (m.getAuthors() == null) {
            return List.of();
        }
        return m.getAuthors().stream().map(AuthorEntity::getName).filter(Objects::nonNull).toList();
    }
}
