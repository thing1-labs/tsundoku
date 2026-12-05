package org.booklore.tsundoku.integration;

import org.booklore.model.dto.BookMetadata;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DeliveryServiceTest {

    private final DeliveryRepository repository = mock(DeliveryRepository.class);
    private final DeliveryService service = new DeliveryService(repository, mock(IntegrationRepository.class));

    private void known(String catalogId, Duration age) {
        when(repository.findById("A.epub")).thenReturn(Optional.of(new DeliveryEntity("A.epub", catalogId, Instant.now().minus(age), null)));
    }

    private String idAfterImport(String before) {
        BookMetadata m = BookMetadata.builder().title("Another title").hardcoverBookId(before).build();
        service.addKnownId("A.epub", m);
        return m.getHardcoverBookId();
    }

    @Test
    void aDeliveredFileGetsTheIdOfTheBookThatWasRequested() {
        known("hardcover:587448", Duration.ofMinutes(5));
        assertThat(idAfterImport(null)).isEqualTo("587448");
        assertThat(idAfterImport(" ")).isEqualTo("587448");
    }

    @Test
    void anIdTheMetadataAlreadyHasIsKept() {
        known("hardcover:587448", Duration.ofMinutes(5));
        assertThat(idAfterImport("42")).isEqualTo("42");
    }

    @Test
    void unknownFilesOldDeliveriesAndOddIdsChangeNothing() {
        when(repository.findById("A.epub")).thenReturn(Optional.empty());
        assertThat(idAfterImport(null)).isNull();
        known("hardcover:587448", Duration.ofDays(91));
        assertThat(idAfterImport(null)).isNull();
        known("other:1", Duration.ofMinutes(5));
        assertThat(idAfterImport(null)).isNull();
        service.addKnownId("A.epub", null);
    }
}
