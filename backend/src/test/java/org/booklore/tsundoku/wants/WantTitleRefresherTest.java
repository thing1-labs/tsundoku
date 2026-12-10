package org.booklore.tsundoku.wants;

import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.wants.WantEntity.Status;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WantTitleRefresherTest {

    private final WantRepository wants = mock(WantRepository.class);
    private final CatalogService catalog = mock(CatalogService.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final WantTitleRefresher refresher = new WantTitleRefresher(wants, catalog, tx);

    WantTitleRefresherTest() {
        when(tx.execute(any())).thenAnswer(i -> i.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
    }

    private static WantEntity want(String catalogId, String title, Status status) {
        return WantEntity.builder().userId(1L).catalogId(catalogId).title(title).authors("Neal Stephenson").status(status).build();
    }

    @Test
    void openWantsTakeTheCurrentTitleAndDeclinedOnesAreLeftAlone() { // hl-67n.107
        WantEntity open = want("hardcover:427434", "Взлет и падение ДОДО", Status.WANTED);
        WantEntity declined = want("hardcover:5", "Old title", Status.DECLINED);
        WantEntity comic = want("comicvine:9", "A comic", Status.QUEUED);
        when(wants.findAll()).thenReturn(List.of(open, declined, comic));
        when(catalog.booksByHardcoverIds(List.of(427434L))).thenReturn(List.of(WantServiceTest.book("hardcover:427434", "The Rise and Fall of D.O.D.O.")));
        when(wants.findByCatalogIdIn(any())).thenReturn(List.of(open));

        assertThat(refresher.refresh()).isEqualTo(1);
        assertThat(open.getTitle()).isEqualTo("The Rise and Fall of D.O.D.O.");
        assertThat(declined.getTitle()).isEqualTo("Old title");
        verify(wants).save(open);
    }

    @Test
    void nothingToLookUpMeansNoHardcoverCall() {
        when(wants.findAll()).thenReturn(List.of(want("hardcover:5", "Declined", Status.DECLINED)));
        assertThat(refresher.refresh()).isZero();
        verifyNoInteractions(catalog);
    }

    @Test
    void theScheduledRunSkipsWhenHardcoverIsNotSetUp() {
        when(wants.findAll()).thenReturn(List.of(want("hardcover:1", "A", Status.WANTED)));
        when(catalog.booksByHardcoverIds(any())).thenThrow(new CatalogUnavailableException(CatalogUnavailableException.Reason.NOT_CONFIGURED, "not set up"));
        refresher.scheduled();
        verify(wants, never()).save(any());
    }
}
