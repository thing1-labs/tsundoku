package org.booklore.tsundoku.matching;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.repository.BookRepository;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Tsundoku: takes the series out of the titles of books already in a library (hl-67n.33). New books
 * get this when their files are read; this is for the ones read before. Changes the database only,
 * like any metadata edit; locked fields are never touched.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeriesInTitleService {

    private final BookRepository bookRepository;
    private final LocalLibrary localLibrary;

    public record Change(Long bookId, String oldTitle, String newTitle, String oldSeries, String newSeries,
                         Float oldNumber, Float newNumber) {
    }

    @Transactional(readOnly = true)
    public List<Change> preview(Long libraryId) {
        return changes(libraryId).stream().map(Planned::change).toList();
    }

    @Transactional
    public List<Change> apply(Long libraryId) {
        List<Planned> planned = changes(libraryId);
        for (Planned p : planned) {
            BookMetadataEntity m = p.metadata();
            m.setTitle(p.change().newTitle());
            m.setSeriesName(p.change().newSeries());
            m.setSeriesNumber(p.change().newNumber());
        }
        if (!planned.isEmpty()) {
            localLibrary.invalidate(); // titles and series of owned books changed
        }
        log.info("Tsundoku: took the series out of {} title(s) in library {}", planned.size(), libraryId);
        return planned.stream().map(Planned::change).toList();
    }

    private record Planned(BookMetadataEntity metadata, Change change) {
    }

    private List<Planned> changes(Long libraryId) {
        List<Planned> out = new ArrayList<>();
        for (BookEntity book : bookRepository.findAllWithMetadataByLibraryId(libraryId)) {
            BookMetadataEntity m = book.getMetadata();
            if (m == null || Boolean.TRUE.equals(book.getDeleted()) || Boolean.TRUE.equals(m.getTitleLocked())) {
                continue;
            }
            String fileName = book.getPrimaryBookFile() == null ? null : book.getPrimaryBookFile().getFileName();
            plan(m, fileName).ifPresent(c -> out.add(new Planned(m, new Change(book.getId(), m.getTitle(), c.newTitle(),
                    m.getSeriesName(), c.newSeries(), m.getSeriesNumber(), c.newNumber()))));
        }
        out.sort(Comparator.comparing(p -> p.change().newTitle(), String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** The new title, series and number for one book, or empty when nothing should change. */
    static Optional<Change> plan(BookMetadataEntity m) {
        return plan(m, null);
    }

    static Optional<Change> plan(BookMetadataEntity m, String fileName) {
        List<String> authors = m.getAuthors() == null ? List.of()
                : m.getAuthors().stream().map(AuthorEntity::getName).toList();
        if (SeriesInTitle.isBareFileName(m.getTitle(), fileName, authors)) {
            return Optional.empty(); // "Series #5 - Author.cbr" with no author known: leave it to a metadata fetch
        }
        Optional<SeriesInTitle.Parsed> parsed = SeriesInTitle.parse(m.getTitle(), authors);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        SeriesInTitle.Parsed p = parsed.get();
        if (SeriesInTitle.keepVolumeTitle(m.getTitle())) {
            return Optional.empty(); // "Hellboy Vol. 5: Conqueror Worm" stays as it is
        }
        boolean hasSeries = m.getSeriesName() != null && !m.getSeriesName().isBlank();
        String series = m.getSeriesName();
        Float number = m.getSeriesNumber();
        if (hasSeries) {
            if (!SeriesInTitle.sameSeries(series, p.series())) {
                return Optional.empty(); // the title names another series than the book has: leave it to a person
            }
        } else {
            if (Boolean.TRUE.equals(m.getSeriesNameLocked())) {
                return Optional.empty();
            }
            series = p.series();
        }
        // without a series, the old number is left over from somewhere else (an audiobook's track number)
        boolean replaceNumber = number == null || !hasSeries;
        if (replaceNumber && !Boolean.TRUE.equals(m.getSeriesNumberLocked())) {
            number = p.number();
        }
        return Optional.of(new Change(null, m.getTitle(), p.title(), m.getSeriesName(), series, m.getSeriesNumber(), number));
    }
}
