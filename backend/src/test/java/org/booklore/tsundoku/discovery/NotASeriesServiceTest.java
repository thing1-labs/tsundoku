package org.booklore.tsundoku.discovery;

import org.booklore.config.security.service.AuthenticationService;
import org.booklore.mapper.BookMapper;
import org.booklore.model.MetadataUpdateContext;
import org.booklore.model.entity.BookEntity;
import org.booklore.model.entity.BookMetadataEntity;
import org.booklore.model.websocket.Topic;
import org.booklore.repository.BookRepository;
import org.booklore.service.NotificationService;
import org.booklore.service.metadata.BookMetadataUpdater;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** hl-67n.60: "Not a series" clears and locks the series on each of the caller's books. */
@ExtendWith(MockitoExtension.class)
class NotASeriesServiceTest {

    @Mock private CatalogLinkService links;
    @Mock private BookRepository books;
    @Mock private BookMetadataUpdater updater;
    @Mock private NotificationService notifications;
    @Mock private BookMapper bookMapper;
    @Mock private PlatformTransactionManager transactions;
    @Mock private AuthenticationService authentication;

    private NotASeriesService service;

    @BeforeEach
    void setUp() {
        service = new NotASeriesService(links, books, updater, notifications, bookMapper, transactions, authentication);
    }

    private static BookEntity book(long id) {
        BookEntity b = new BookEntity();
        b.setId(id);
        BookMetadataEntity m = new BookMetadataEntity();
        m.setSeriesName("In a Nutshell (O'Reilly)");
        b.setMetadata(m);
        return b;
    }

    @Test
    void eachBookIsClearedThroughTheUpdaterAndLocked() {
        BookEntity a = book(1);
        BookEntity b = book(2);
        when(links.seriesBookIds("In a Nutshell (O'Reilly)", Optional.of(Set.of(5L)))).thenReturn(List.of(1L, 2L, 3L));
        when(books.findByIdFull(1L)).thenReturn(Optional.of(a));
        when(books.findByIdFull(2L)).thenReturn(Optional.of(b));
        when(books.findByIdFull(3L)).thenReturn(Optional.empty());   // deleted meanwhile

        int cleared = service.clear("In a Nutshell (O'Reilly)", Optional.of(Set.of(5L)));

        assertThat(cleared).isEqualTo(2);
        ArgumentCaptor<MetadataUpdateContext> ctx = ArgumentCaptor.forClass(MetadataUpdateContext.class);
        verify(updater, times(2)).setBookMetadata(ctx.capture());
        MetadataUpdateContext first = ctx.getAllValues().getFirst();
        assertThat(first.isUserEdit()).isTrue();
        assertThat(first.getMetadataUpdateWrapper().getClearFlags().isSeriesName()).isTrue();
        assertThat(first.getMetadataUpdateWrapper().getClearFlags().isSeriesNumber()).isTrue();
        assertThat(first.getMetadataUpdateWrapper().getClearFlags().isSeriesTotal()).isTrue();
        assertThat(a.getMetadata().getSeriesNameLocked()).isTrue();
        assertThat(a.getMetadata().getSeriesNumberLocked()).isTrue();
        assertThat(b.getMetadata().getSeriesTotalLocked()).isTrue();
        verify(notifications, times(2)).sendMessage(eq(Topic.BOOK_UPDATE), any());
        verify(transactions, times(3)).commit(any());
    }
}
