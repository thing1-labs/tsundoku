package org.booklore.service.library;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.Book;
import org.booklore.exception.ApiError;
import org.booklore.mapper.BookMapper;
import org.booklore.model.dto.settings.LibraryFile;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookFileEntity;
import org.booklore.model.entity.LibraryEntity;
import org.booklore.model.entity.LibraryPathEntity;
import org.booklore.model.websocket.LogNotification;
import org.booklore.model.websocket.Topic;
import org.booklore.repository.BookAdditionalFileRepository;
import org.booklore.repository.BookRepository;
import org.booklore.repository.LibraryRepository;
import org.booklore.service.NotificationService;
import org.booklore.service.file.FileFingerprint;
import org.booklore.task.options.RescanLibraryContext;
import org.booklore.util.FileUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@AllArgsConstructor
@Service
@Slf4j
public class LibraryProcessingService {

    private final LibraryRepository libraryRepository;
    private final BookRepository bookRepository;
    private final NotificationService notificationService;
    private final BookAdditionalFileRepository bookAdditionalFileRepository;
    private final FileAsBookProcessor fileAsBookProcessor;
    private final BookRestorationService bookRestorationService;
    private final BookDeletionService bookDeletionService;
    private final LibraryFileHelper libraryFileHelper;
    private final BookGroupingService bookGroupingService;
    private final BookCoverGenerator bookCoverGenerator;
    private final BookMapper bookMapper;
    @PersistenceContext
    private final EntityManager entityManager;
    // TSUNDOKU: the scan's preparation and writes run in short transactions; the file groups,
    // which each take their own REQUIRES_NEW transaction, run outside them (hl-67n.17)
    private final TransactionTemplate transactionTemplate;

    /**
     * TSUNDOKU (hl-67n.17): upstream held one transaction for the whole scan. Its connection sat
     * idle while every file group used a second one, and a scan longer than MariaDB's idle timeout
     * failed at the end (production, 11-13). Now only the reading and grouping run in a transaction.
     */
    public void processLibrary(long libraryId) {
        record Prepared(LibraryEntity library, Map<String, List<LibraryFile>> groups) {
        }
        Prepared prepared = transactionTemplate.execute(status -> {
            LibraryEntity libraryEntity = libraryRepository.findByIdWithPaths(libraryId).orElseThrow(() -> ApiError.LIBRARY_NOT_FOUND.createException(libraryId));
            notificationService.sendMessage(Topic.LOG, LogNotification.info("Started processing library: " + libraryEntity.getName()));
            try {
                List<LibraryFile> libraryFiles = libraryFileHelper.getLibraryFiles(libraryEntity);
                List<BookEntity> existingBooks = bookRepository.findAllByLibraryIdForRescan(libraryId);
                List<BookFileEntity> allAdditionalFiles = bookAdditionalFileRepository.findByLibraryId(libraryEntity.getId());

                List<LibraryFile> newFiles = libraryFileHelper.detectNewBookPaths(libraryFiles, existingBooks, allAdditionalFiles);

                // Use BookGroupingService for consistent grouping based on organization mode
                return new Prepared(libraryEntity, bookGroupingService.groupForInitialScan(newFiles, libraryEntity));
            } catch (IOException e) {
                log.error("Failed to process library {}: {}", libraryEntity.getName(), e.getMessage(), e);
                notificationService.sendMessage(Topic.LOG, LogNotification.error("Failed to process library: " + libraryEntity.getName() + " - " + e.getMessage()));
                throw new UncheckedIOException("Library processing failed", e);
            }
        });
        fileAsBookProcessor.processLibraryFilesGrouped(prepared.groups(), prepared.library());

        notificationService.sendMessage(Topic.LOG, LogNotification.info("Finished processing library: " + prepared.library().getName()));
    }

    /** TSUNDOKU (hl-67n.17): as {@link #processLibrary}; the deletions, restores and attaches stay in one transaction. */
    public void rescanLibrary(RescanLibraryContext context) throws IOException {
        RescanPlan prepared;
        try {
            prepared = transactionTemplate.execute(status -> {
                try {
                    return prepareRescan(context);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }

        // Process new book groups
        fileAsBookProcessor.processLibraryFilesGrouped(prepared.groups(), prepared.library());

        for (Book modifiedBook : prepared.modified()) {
            notificationService.sendMessage(Topic.BOOK_UPDATE, modifiedBook);
        }

        notificationService.sendMessage(Topic.LOG, LogNotification.info("Finished refreshing library: " + prepared.library().getName()));
    }

    private record RescanPlan(LibraryEntity library, Map<String, List<LibraryFile>> groups, List<Book> modified) {
    }

    private RescanPlan prepareRescan(RescanLibraryContext context) throws IOException {
        long libraryId = context.getLibraryId();
        LibraryEntity libraryEntity = libraryRepository.findByIdWithPaths(libraryId)
                .orElseThrow(() -> ApiError.LIBRARY_NOT_FOUND.createException(libraryId));
        notificationService.sendMessage(Topic.LOG, LogNotification.info("Started refreshing library: " + libraryEntity.getName()));

        validateLibraryPathsAccessible(libraryEntity);

        List<BookEntity> books = bookRepository.findAllByLibraryIdForRescan(libraryId);

        List<LibraryFile> allLibraryFiles = libraryFileHelper.getAllLibraryFiles(libraryEntity);
        List<LibraryFile> filteredFiles = libraryFileHelper.filterByAllowedFormats(
                allLibraryFiles, libraryEntity.getAllowedFormats());

        int existingBookCount = books.size();
        if (existingBookCount > 0 && allLibraryFiles.isEmpty()) {
            String paths = libraryEntity.getLibraryPaths().stream()
                    .map(LibraryPathEntity::getPath)
                    .collect(Collectors.joining(", "));
            log.error("Library '{}' has {} existing books but scan found 0 files. Paths may be offline: {}",
                    libraryEntity.getName(), existingBookCount, paths);
            throw ApiError.LIBRARY_PATH_NOT_ACCESSIBLE.createException(paths);
        }

        List<BookFileEntity> allAdditionalFiles = bookAdditionalFileRepository.findByLibraryId(libraryEntity.getId());

        List<Long> additionalFileIds = libraryFileHelper.detectDeletedAdditionalFiles(allLibraryFiles, allAdditionalFiles);
        if (!additionalFileIds.isEmpty()) {
            log.info("Detected {} removed additional files in library: {}", additionalFileIds.size(), libraryEntity.getName());
            bookDeletionService.deleteRemovedAdditionalFiles(additionalFileIds);
        }
        List<Long> bookIds = libraryFileHelper.detectDeletedBookIds(allLibraryFiles, books);
        if (!bookIds.isEmpty()) {
            log.info("Detected {} removed books in library: {}", bookIds.size(), libraryEntity.getName());
            bookDeletionService.processDeletedLibraryFiles(bookIds, allLibraryFiles);
        }
        bookRestorationService.restoreDeletedBooks(allLibraryFiles);
        bookDeletionService.purgeDisallowedFormats(libraryEntity);
        entityManager.clear();
        // Re-fetch fresh state after entity manager was cleared
        libraryEntity = libraryRepository.findByIdWithPaths(libraryId)
                .orElseThrow(() -> ApiError.LIBRARY_NOT_FOUND.createException(libraryId));
        books = bookRepository.findAllByLibraryIdForRescan(libraryId);

        // Refresh stored size/hash for files modified in place (same path, changed content),
        // which detectNewBookPaths would otherwise skip because the path already exists.
        List<BookEntity> modifiedBooks = syncModifiedBookFiles(books);

        List<LibraryFile> newFiles = libraryFileHelper.detectNewBookPaths(filteredFiles, books, allAdditionalFiles);

        // Use BookGroupingService to determine what to attach vs create new
        BookGroupingService.GroupingResult groupingResult = bookGroupingService.groupForRescan(newFiles, libraryEntity);

        // Auto-attach files to existing books
        for (Map.Entry<BookEntity, List<LibraryFile>> entry : groupingResult.filesToAttach().entrySet()) {
            for (LibraryFile file : entry.getValue()) {
                autoAttachFile(entry.getKey(), file);
            }
        }

        // mapped here, while the books are still attached; sent after the new files are in
        List<Book> modified = modifiedBooks.stream().map(b -> bookMapper.toBookWithDescription(b, false)).toList();
        return new RescanPlan(libraryEntity, groupingResult.newBookGroups(), modified);
    }

    public void processLibraryFiles(List<LibraryFile> libraryFiles, LibraryEntity libraryEntity) {
        fileAsBookProcessor.processLibraryFiles(libraryFiles, libraryEntity);
    }

    private List<BookEntity> syncModifiedBookFiles(List<BookEntity> books) {
        List<BookEntity> modifiedBooks = new ArrayList<>();
        for (BookEntity book : books) {
            if (book.getBookFiles() == null) {
                continue;
            }
            boolean bookModified = false;
            for (BookFileEntity bookFile : book.getBookFiles()) {
                bookModified |= syncBookFileIfModified(bookFile);
            }
            if (bookModified) {
                modifiedBooks.add(book);
            }
        }
        return modifiedBooks;
    }

    /**
     * Detect a file that was modified in place (same path, different content) by comparing the
     * stored size against the current on-disk size, and refresh the stored size and content hash
     * when they differ. Files that are missing or unreadable are left untouched here; removals are
     * handled separately by the deletion detection above. Any failure (e.g. an unreadable
     * audiobook folder) is confined to this file so it doesn't abort the sync for the rest of the library.
     */
    private boolean syncBookFileIfModified(BookFileEntity bookFile) {
        Path fullPath;
        try {
            fullPath = bookFile.getFullFilePath();
        } catch (IllegalStateException e) {
            // Fileless or incomplete record: nothing on disk to sync.
            return false;
        }

        try {
            Long actualSizeKb = bookFile.isFolderBased()
                    ? FileUtils.getFolderSizeInKb(fullPath)
                    : FileUtils.getFileSizeInKb(fullPath);
            if (actualSizeKb == null) {
                return false;
            }

            Long storedSizeKb = bookFile.getFileSizeKb();
            if (storedSizeKb != null && storedSizeKb.equals(actualSizeKb)) {
                return false;
            }

            String newHash = bookFile.isFolderBased()
                    ? FileFingerprint.generateFolderHash(fullPath)
                    : FileFingerprint.generateHash(fullPath);
            bookFile.setFileSizeKb(actualSizeKb);
            bookFile.setCurrentHash(newHash);
            bookAdditionalFileRepository.save(bookFile);
            log.info("Refreshed metadata for modified file '{}' (size {} KB -> {} KB)",
                    bookFile.getFileName(), storedSizeKb, actualSizeKb);
            return true;
        } catch (Exception e) {
            log.error("Failed to refresh metadata for modified file '{}': {}", bookFile.getFileName(), e.getMessage());
            return false;
        }
    }

    private void validateLibraryPathsAccessible(LibraryEntity libraryEntity) {
        for (var pathEntity : libraryEntity.getLibraryPaths()) {
            Path path = Path.of(pathEntity.getPath());
            if (!Files.exists(path) || !Files.isDirectory(path) || !Files.isReadable(path)) {
                log.error("Library path not accessible: {}", path);
                throw ApiError.LIBRARY_PATH_NOT_ACCESSIBLE.createException(path.toString());
            }
        }
    }

    private void autoAttachFile(BookEntity book, LibraryFile file) {
        // Check if file already exists to prevent duplicates during concurrent rescans
        var existing = bookAdditionalFileRepository.findByLibraryPath_IdAndFileSubPathAndFileName(
                file.getLibraryPathEntity().getId(), file.getFileSubPath(), file.getFileName());
        if (existing.isPresent()) {
            log.debug("Additional file already exists, skipping: {}", file.getFileName());
            return;
        }

        // Set libraryPath if not set (fileless books like physical books don't have one)
        if (book.getLibraryPath() == null) {
            book.setLibraryPath(file.getLibraryPathEntity());
        } else if (!book.getLibraryPath().getId().equals(file.getLibraryPathEntity().getId())) {
            // Book already has a different libraryPath - cannot attach files from different paths
            log.warn("Cannot attach file '{}' to book id={}: file is in libraryPath {} but book is in libraryPath {}",
                    file.getFileName(), book.getId(), file.getLibraryPathEntity().getId(), book.getLibraryPath().getId());
            return;
        }

        String hash = file.isFolderBased()
                ? FileFingerprint.generateFolderHash(file.getFullPath())
                : FileFingerprint.generateHash(file.getFullPath());
        Long fileSizeKb = file.isFolderBased()
                ? FileUtils.getFolderSizeInKb(file.getFullPath())
                : FileUtils.getFileSizeInKb(file.getFullPath());
        BookFileEntity additionalFile = BookFileEntity.builder()
                .book(book)
                .fileName(file.getFileName())
                .fileSubPath(file.getFileSubPath())
                .isBookFormat(true)
                .bookType(file.getBookFileType())
                .folderBased(file.isFolderBased())
                .fileSizeKb(fileSizeKb)
                .initialHash(hash)
                .currentHash(hash)
                .addedOn(Instant.now())
                .build();

        try {
            bookAdditionalFileRepository.save(additionalFile);
            String primaryFileName = book.hasFiles() ? book.getPrimaryBookFile().getFileName() : "book#" + book.getId();
            log.info("Auto-attached new format {} to existing book: {}", file.getFileName(), primaryFileName);
            bookCoverGenerator.generateCoverFromAdditionalFile(book, file);
        } catch (Exception e) {
            log.error("Error auto-attaching file {}: {}", file.getFileName(), e.getMessage());
        }
    }
}
