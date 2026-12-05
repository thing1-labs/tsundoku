package org.booklore.tsundoku.discovery;

import lombok.extern.slf4j.Slf4j;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.mapper.BookMapper;
import org.booklore.model.MetadataClearFlags;
import org.booklore.model.MetadataUpdateContext;
import org.booklore.model.MetadataUpdateWrapper;
import org.booklore.model.dto.BookMetadata;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.model.websocket.Topic;
import org.booklore.repository.BookRepository;
import org.booklore.service.NotificationService;
import org.booklore.service.metadata.BookMetadataUpdater;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Tsundoku (hl-67n.60): "Not a series". Files bring publisher lines into the series field ("In a
 * Nutshell (O'Reilly)", "FT Press Science"); 26 of the 44 library series Hardcover didn't know were
 * such. This clears the series from the books and locks it, so a rescan of the files doesn't put
 * it back. Each book goes through upstream's metadata updater in its own transaction, as upstream's
 * bulk edit does, so file writing and notifications behave the same.
 */
@Slf4j
@Service
public class NotASeriesService {

    private final CatalogLinkService links;
    private final BookRepository books;
    private final BookMetadataUpdater updater;
    private final NotificationService notifications;
    private final BookMapper bookMapper;
    private final TransactionTemplate perBook;
    private final AuthenticationService authentication;

    public NotASeriesService(CatalogLinkService links, BookRepository books, BookMetadataUpdater updater,
                             NotificationService notifications, BookMapper bookMapper, PlatformTransactionManager transactions,
                             AuthenticationService authentication) {
        this.links = links;
        this.books = books;
        this.updater = updater;
        this.notifications = notifications;
        this.bookMapper = bookMapper;
        this.perBook = new TransactionTemplate(transactions);
        this.perBook.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.authentication = authentication;
    }

    /** Within the libraries the caller can see; a series only in others is "not found", as on the series page. */
    public int clearForCurrentUser(String seriesName) {
        return clear(seriesName, LocalLibrary.visibleLibraries(authentication.getAuthenticatedUser()));
    }

    /** Clears the series from the caller's books in it; returns how many books changed. */
    public int clear(String seriesName, Optional<Set<Long>> libraries) {
        List<Long> ids = links.seriesBookIds(seriesName, libraries);
        int done = 0;
        for (Long id : ids) {
            Boolean changed = perBook.execute(status -> clearOne(id));
            if (Boolean.TRUE.equals(changed)) {
                done++;
            }
        }
        log.info("Not a series: cleared '{}' from {} of {} books", seriesName, done, ids.size());
        return done;
    }

    private boolean clearOne(long bookId) {
        BookEntity book = books.findByIdFull(bookId).orElse(null);
        if (book == null || book.getMetadata() == null) {
            return false;
        }
        MetadataClearFlags clear = new MetadataClearFlags();
        clear.setSeriesName(true);
        clear.setSeriesNumber(true);
        clear.setSeriesTotal(true);
        updater.setBookMetadata(MetadataUpdateContext.builder()
                .bookEntity(book)
                .metadataUpdateWrapper(MetadataUpdateWrapper.builder().metadata(BookMetadata.builder().build()).clearFlags(clear).build())
                .updateThumbnail(false)
                .userEdit(true)
                .build());
        BookMetadataEntity m = book.getMetadata();
        m.setSeriesNameLocked(true);
        m.setSeriesNumberLocked(true);
        m.setSeriesTotalLocked(true);
        notifications.sendMessage(Topic.BOOK_UPDATE, bookMapper.toBookWithDescription(book, true));
        return true;
    }
}
