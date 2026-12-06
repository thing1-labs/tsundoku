package org.booklore.tsundoku.bookdrop;

import org.booklore.model.entity.BookdropFileEntity;
import org.booklore.model.enums.BookFileExtension;
import org.booklore.model.enums.BookFileType;
import org.booklore.exception.ApiError;
import org.springframework.data.domain.Pageable;
import org.booklore.repository.BookdropFileRepository;
import org.booklore.tsundoku.integration.DeliveryService;
import org.booklore.tsundoku.state.TsundokuState;
import org.booklore.tsundoku.wants.WantEntity;
import org.booklore.tsundoku.wants.WantRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.util.*;

/**
 * The main library, each user's library for their requests, and the default destination of each
 * BookDrop file (hl-67n.101). Jarod (12-06): "Each user should be able to have their own, although
 * the default should be the main library."
 */
@Service
public class ImportDestinationService {

    static final String MAIN_LIBRARY = "library.main";
    static final String REQUEST_LIBRARY_PREFIX = "library.requests.user.";

    private final JdbcTemplate jdbc;
    private final TsundokuState state;
    private final BookdropFileRepository bookdrop;
    private final WantRepository wants;
    private final DeliveryService deliveries;

    public ImportDestinationService(JdbcTemplate jdbc, TsundokuState state, BookdropFileRepository bookdrop,
                                    WantRepository wants, DeliveryService deliveries) {
        this.jdbc = jdbc;
        this.state = state;
        this.bookdrop = bookdrop;
        this.wants = wants;
        this.deliveries = deliveries;
    }

    public record LibraryChoice(long id, String name) {
    }

    public record FileDestination(long fileId, long libraryId, Long pathId, boolean audiobook, ImportDestinations.Why why) {
    }

    /** Every library, oldest first. */
    public List<LibraryChoice> libraries() {
        return jdbc.query("SELECT id, name FROM library ORDER BY id", (rs, i) -> new LibraryChoice(rs.getLong(1), rs.getString(2)));
    }

    /** The one set by an admin while it still exists, otherwise the oldest library; empty with no libraries. */
    public Optional<Long> mainLibrary() {
        List<LibraryChoice> all = libraries();
        Optional<Long> set = state.getLong(MAIN_LIBRARY).filter(id -> all.stream().anyMatch(l -> l.id() == id));
        return set.or(() -> all.stream().findFirst().map(LibraryChoice::id));
    }

    public void setMainLibrary(long libraryId) {
        requireLibrary(libraryId);
        state.set(MAIN_LIBRARY, String.valueOf(libraryId));
    }

    /** The library this user chose for their requests, while it exists and they may still see it. */
    public Optional<Long> requestLibrary(long userId) {
        return state.getLong(REQUEST_LIBRARY_PREFIX + userId).filter(id -> canSee(userId, id));
    }

    /** Null clears the choice: the main library again. */
    public void setRequestLibrary(long userId, Long libraryId) {
        if (libraryId != null) {
            requireLibrary(libraryId);
            if (!canSee(userId, libraryId)) {
                throw ApiError.FORBIDDEN.createException("You can't see that library.");
            }
        }
        state.set(REQUEST_LIBRARY_PREFIX + userId, libraryId == null ? "" : String.valueOf(libraryId));
    }

    /** A default destination for every file waiting in BookDrop. */
    @Transactional(readOnly = true)
    public List<FileDestination> destinations() {
        Optional<Long> main = mainLibrary();
        if (main.isEmpty()) {
            return List.of();
        }
        List<ImportDestinations.Folder> folders = folders();
        Map<String, String> delivered = deliveries.catalogIdsByFileName();
        List<FileDestination> out = new ArrayList<>();
        for (BookdropFileEntity f : bookdrop.findAllByStatus(BookdropFileEntity.Status.PENDING_REVIEW, Pageable.unpaged()).getContent()) {
            boolean audiobook = isAudiobook(f);
            String catalogId = delivered.get(f.getFileName());
            List<Optional<Long>> requesters = catalogId == null ? List.of() : wants.findByCatalogId(catalogId).stream()
                    .filter(w -> w.getStatus() != WantEntity.Status.DECLINED && w.getStatus() != WantEntity.Status.LISTED)
                    .map(w -> requestLibrary(w.getUserId())).toList();
            ImportDestinations.Destination d = ImportDestinations.choose(requesters, main.get(), audiobook, folders);
            out.add(new FileDestination(f.getId(), d.libraryId(), d.pathId(), audiobook, d.why()));
        }
        return out;
    }

    private static boolean isAudiobook(BookdropFileEntity f) {
        // A folder of audio files has no extension; BookDrop lists it by its folder name (hl-67n.62.2).
        Optional<BookFileType> type = BookFileExtension.fromFileName(f.getFileName()).map(BookFileExtension::getType);
        if (type.isEmpty() && f.getFilePath() != null) {
            type = AudiobookFolder.typeOf(Path.of(f.getFilePath()));
        }
        return type.map(t -> t == BookFileType.AUDIOBOOK).orElse(false);
    }

    /** Book counts per folder. Older book files carry no folder of their own; their book's folder counts. */
    private List<ImportDestinations.Folder> folders() {
        Map<Long, long[]> counts = new HashMap<>();
        jdbc.query("SELECT COALESCE(bf.library_path_id, b.library_path_id), bf.book_type = 'AUDIOBOOK', COUNT(*)"
                        + " FROM book_file bf JOIN book b ON b.id = bf.book_id"
                        + " WHERE COALESCE(b.deleted, 0) = 0 AND bf.is_book = 1 GROUP BY 1, 2",
                rs -> {
                    long path = rs.getLong(1);
                    if (!rs.wasNull()) {
                        counts.computeIfAbsent(path, k -> new long[2])[rs.getBoolean(2) ? 1 : 0] += rs.getLong(3);
                    }
                });
        return jdbc.query("SELECT library_id, id FROM library_path ORDER BY id", (rs, i) -> {
            long[] c = counts.getOrDefault(rs.getLong(2), new long[2]);
            return new ImportDestinations.Folder(rs.getLong(1), rs.getLong(2), c[0], c[1]);
        });
    }

    public boolean canSee(long userId, long libraryId) {
        Integer admin = jdbc.query("SELECT permission_admin FROM user_permissions WHERE user_id = ?",
                rs -> rs.next() ? rs.getInt(1) : 0, userId);
        if (admin != null && admin == 1) {
            return libraries().stream().anyMatch(l -> l.id() == libraryId);
        }
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM user_library_mapping WHERE user_id = ? AND library_id = ?",
                Long.class, userId, libraryId);
        return n != null && n > 0;
    }

    private void requireLibrary(long libraryId) {
        if (libraries().stream().noneMatch(l -> l.id() == libraryId)) {
            throw ApiError.GENERIC_NOT_FOUND.createException("No library " + libraryId);
        }
    }
}
