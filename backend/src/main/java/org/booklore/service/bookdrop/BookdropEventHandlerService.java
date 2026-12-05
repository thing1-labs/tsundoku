package org.booklore.service.bookdrop;

import org.booklore.config.AppProperties;
import org.booklore.model.BookDropFileEvent;
import org.booklore.model.entity.BookdropFileEntity;
import org.booklore.model.enums.BookFileExtension;
import org.booklore.model.enums.PermissionType;
import org.booklore.model.websocket.LogNotification;
import org.booklore.model.websocket.Topic;
import org.booklore.repository.BookdropFileRepository;
import org.booklore.service.NotificationService;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.tsundoku.bookdrop.AudiobookFolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

@Slf4j
@Service
public class BookdropEventHandlerService implements SmartLifecycle {

    private static final int LIFECYCLE_PHASE = 10;

    private final BookdropFileRepository bookdropFileRepository;
    private final NotificationService notificationService;
    private final BookdropNotificationService bookdropNotificationService;
    private final AppSettingService appSettingService;
    private final BookdropMetadataService bookdropMetadataService;
    private final AppProperties appProperties;

    private static final long STABILITY_CHECK_INTERVAL_MS = 500;
    private static final int STABILITY_REQUIRED_CHECKS = 3;
    private static final long STABILITY_MAX_WAIT_MS = 30_000;

    private final BlockingQueue<BookDropFileEvent> fileQueue = new LinkedBlockingQueue<>();
    private volatile boolean running;
    private Thread workerThread;

    public BookdropEventHandlerService(
            BookdropFileRepository bookdropFileRepository,
            NotificationService notificationService,
            BookdropNotificationService bookdropNotificationService,
            AppSettingService appSettingService,
            BookdropMetadataService bookdropMetadataService,
            AppProperties appProperties) {
        this.bookdropFileRepository = bookdropFileRepository;
        this.notificationService = notificationService;
        this.bookdropNotificationService = bookdropNotificationService;
        this.appSettingService = appSettingService;
        this.bookdropMetadataService = bookdropMetadataService;
        this.appProperties = appProperties;
    }

    @Override
    public void start() {
        running = true;
        workerThread = new Thread(this::processQueue, "BookdropFileProcessor");
        workerThread.start();
    }

    @Override
    public void stop() {
        stop(() -> {});
    }

    @Override
    public void stop(Runnable callback) {
        log.info("Stopping BookdropEventHandlerService...");
        running = false;
        if (workerThread != null) {
            workerThread.interrupt();
            try {
                workerThread.join(5000);
            } catch (InterruptedException e) {
                log.warn("Interrupted while waiting for BookdropEventHandlerService workerThread to stop");
                Thread.currentThread().interrupt();
            }
        }
        log.info("Stopped BookdropEventHandlerService");
        callback.run();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return LIFECYCLE_PHASE;
    }

    public void enqueueFile(Path file, WatchEvent.Kind<?> kind) {
        BookDropFileEvent event = new BookDropFileEvent(file, kind);
        if (!fileQueue.contains(event)) {
            fileQueue.offer(event);
        }
    }

    private void processQueue() {
        while (running) {
            try {
                processFile(fileQueue.take());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.info("File processing thread interrupted, shutting down.");
            }
        }
    }

    public void processFile(BookDropFileEvent event) {
        Path file = event.getFile();
        WatchEvent.Kind<?> kind = event.getKind();

        if (kind == StandardWatchEventKinds.ENTRY_CREATE || kind == StandardWatchEventKinds.ENTRY_MODIFY) {
            try {
                if (!Files.exists(file)) {
                    log.warn("File does not exist, ignoring: {}", file);
                    return;
                }

                // TSUNDOKU: an audiobook of several files is one item (hl-67n.62.2)
                boolean audiobookFolder = AudiobookFolder.is(file);
                if (Files.isDirectory(file) && !audiobookFolder) {
                    log.info("New folder detected in bookdrop, ignoring: {}", file);
                    return;
                }

                String filePath = file.toAbsolutePath().toString();
                String fileName = file.getFileName().toString();

                if (!audiobookFolder && BookFileExtension.fromFileName(fileName).isEmpty()) {
                    log.info("Unsupported file type detected, ignoring file: {}", fileName);
                    return;
                }

                if (bookdropFileRepository.findByFilePath(filePath).isPresent()) {
                    log.info("File already exists in Bookdrop and is pending review or acceptance: {}", filePath);
                    return;
                }

                if (!waitForFileStability(file)) {
                    log.warn("File did not stabilize within timeout, skipping: {}", file);
                    return;
                }

                // TSUNDOKU: the wait above may have seen the rest of a folder arrive
                if (!audiobookFolder && belongsToAudiobookFolder(file)) {
                    log.info("File is part of an audiobook folder: {}", file);
                    enqueueFile(file.getParent(), StandardWatchEventKinds.ENTRY_CREATE);
                    return;
                }
                if (audiobookFolder
                        && (!AudiobookFolder.is(file) || bookdropFileRepository.existsByFilePathStartingWith(filePath + "/"))) {
                    log.info("Not handling folder as one audiobook, its files are listed or it changed: {}", file);
                    return;
                }

                log.info("Handling new bookdrop file: {}", file);

                int queueSize = fileQueue.size();
                notificationService.sendMessageToPermissions(
                        Topic.LOG,
                        LogNotification.info("Processing bookdrop file: " + fileName + " (" + queueSize + " files remaining)"),
                        Set.of(PermissionType.ADMIN, PermissionType.MANAGE_LIBRARY)
                );

                BookdropFileEntity bookdropFileEntity = BookdropFileEntity.builder()
                        .filePath(filePath)
                        .fileName(fileName)
                        .fileSize(sizeOf(file))
                        .status(BookdropFileEntity.Status.PENDING_REVIEW)
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build();

                bookdropFileEntity = bookdropFileRepository.save(bookdropFileEntity);

                if (appSettingService.getAppSettings().isMetadataDownloadOnBookdrop()) {
                    bookdropMetadataService.attachInitialMetadata(bookdropFileEntity.getId());
                    bookdropMetadataService.attachFetchedMetadata(bookdropFileEntity.getId());
                } else {
                    bookdropMetadataService.attachInitialMetadata(bookdropFileEntity.getId());
                    log.info("Metadata download is disabled. Only initial metadata extracted for file: {}", bookdropFileEntity.getFileName());
                }

                bookdropNotificationService.sendBookdropFileSummaryNotification();

                if (fileQueue.isEmpty()) {
                    notificationService.sendMessageToPermissions(
                            Topic.LOG,
                            LogNotification.info("All bookdrop files have finished processing"),
                            Set.of(PermissionType.ADMIN, PermissionType.MANAGE_LIBRARY)
                    );
                } else {
                    notificationService.sendMessageToPermissions(
                            Topic.LOG,
                            LogNotification.info("Finished processing bookdrop file: " + fileName + " (" + fileQueue.size() + " files remaining)"),
                            Set.of(PermissionType.ADMIN, PermissionType.MANAGE_LIBRARY)
                    );
                }

            } catch (Exception e) {
                log.error("Error handling bookdrop file: {}", file, e);
            }

        } else if (kind == StandardWatchEventKinds.ENTRY_DELETE) {
            String deletedPath = file.toAbsolutePath().toString();
            log.info("Detected deletion event: {}", deletedPath);

            int deletedCount = bookdropFileRepository.deleteAllByFilePathStartingWith(deletedPath);
            log.info("Deleted {} BookdropFile record(s) from database matching path: {}", deletedCount, deletedPath);

            bookdropNotificationService.sendBookdropFileSummaryNotification();
        }
    }

    private static long sizeOf(Path file) throws IOException {
        return Files.isDirectory(file) ? AudiobookFolder.size(file) : Files.size(file);
    }

    private boolean belongsToAudiobookFolder(Path file) {
        Path dir = file.getParent();
        Path bookdrop = Path.of(appProperties.getBookdropFolder());
        return dir != null && !dir.equals(bookdrop) && AudiobookFolder.is(dir)
                && (bookdropFileRepository.findByFilePath(dir.toAbsolutePath().toString()).isPresent()
                || !bookdropFileRepository.existsByFilePathStartingWith(dir.toAbsolutePath() + "/"));
    }

    private boolean waitForFileStability(Path file) {
        long startTime = System.currentTimeMillis();
        long lastSize = -1;
        int stableCount = 0;

        while (System.currentTimeMillis() - startTime < STABILITY_MAX_WAIT_MS) {
            try {
                if (!Files.exists(file)) {
                    return false;
                }

                long currentSize = sizeOf(file);

                if (currentSize == lastSize && currentSize > 0) {
                    stableCount++;
                    if (stableCount >= STABILITY_REQUIRED_CHECKS) {
                        return true;
                    }
                } else {
                    stableCount = 0;
                }

                lastSize = currentSize;
                Thread.sleep(STABILITY_CHECK_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (IOException e) {
                log.warn("Error checking file size for stability: {}", file, e);
                return false;
            }
        }

        log.warn("File size did not stabilize after {}ms: {}", STABILITY_MAX_WAIT_MS, file);
        return false;
    }
}