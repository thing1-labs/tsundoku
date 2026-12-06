package org.booklore.tsundoku.authors;

import org.booklore.exception.APIException;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.model.enums.MergeMetadataType;
import org.booklore.repository.AuthorRepository;
import org.booklore.service.metadata.MetadataManagementService;
import org.booklore.tsundoku.discovery.CatalogLinkEntity;
import org.booklore.tsundoku.discovery.CatalogLinkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthorDuplicateServiceTest {

    private final AuthorRepository authors = mock(AuthorRepository.class);
    private final CatalogLinkRepository links = mock(CatalogLinkRepository.class);
    private final MetadataManagementService consolidate = mock(MetadataManagementService.class);
    private final AuthorDuplicateService service = new AuthorDuplicateService(mock(AuthorDuplicateQueries.class), authors,
            mock(AuthorDismissalRepository.class), links, mock(LinkedAuthors.class), consolidate);

    private AuthorEntity keep;
    private AuthorEntity other;

    @BeforeEach
    void setUp() {
        keep = author(1, "N. K. Jemisin");
        other = author(2, "N.K. Jemisin");
        when(authors.findAllById(any())).thenReturn(List.of(keep, other));
        when(links.findById(any())).thenReturn(Optional.empty());
    }

    private static AuthorEntity author(long id, String name) {
        AuthorEntity a = new AuthorEntity();
        a.setId(id);
        a.setName(name);
        return a;
    }

    private static CatalogLinkEntity link(long authorId, String catalogId, boolean chosen) {
        return CatalogLinkEntity.builder().kind(CatalogLinkEntity.Kind.AUTHOR).localKey(String.valueOf(authorId))
                .catalogId(catalogId).catalogName("N. K. Jemisin").chosenByUser(chosen).linkedAt(Instant.EPOCH).build();
    }

    @Test
    void combiningHandsTheNamesToUpstreamsConsolidate() {
        AuthorDuplicateService.MergeResult result = service.merge(1, List.of(2L));

        verify(consolidate).consolidateMetadata(MergeMetadataType.authors, List.of("N. K. Jemisin"), List.of("N.K. Jemisin"));
        assertThat(result).isEqualTo(new AuthorDuplicateService.MergeResult(1, "N. K. Jemisin", 1));
    }

    @Test
    void theKeptAuthorTakesTheOthersHardcoverLinkWhenItHasNone() {
        CatalogLinkEntity theirs = link(2, "hardcover:42", true);
        when(links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.AUTHOR, List.of("2"))).thenReturn(List.of(theirs));

        service.merge(1, List.of(2L));

        ArgumentCaptor<CatalogLinkEntity> saved = ArgumentCaptor.forClass(CatalogLinkEntity.class);
        verify(links).save(saved.capture());
        assertThat(saved.getValue().getLocalKey()).isEqualTo("1");
        assertThat(saved.getValue().getCatalogId()).isEqualTo("hardcover:42");
        assertThat(saved.getValue().isChosenByUser()).isTrue();
        verify(links).deleteAll(List.of(theirs));
    }

    @Test
    void theKeptAuthorsOwnLinkStays() {
        when(links.findById(any())).thenReturn(Optional.of(link(1, "hardcover:7", false)));
        when(links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.AUTHOR, List.of("2"))).thenReturn(List.of(link(2, "hardcover:42", true)));

        service.merge(1, List.of(2L));

        verify(links, never()).save(any());
    }

    @Test
    void anEmptyBioAndAsinAreFilledFromTheOthersButLockedOnesAreNot() {
        other.setDescription("Three-time Hugo winner.");
        other.setAsin("B001");
        keep.setAsinLocked(true);

        service.merge(1, List.of(2L));

        assertThat(keep.getDescription()).isEqualTo("Three-time Hugo winner.");
        assertThat(keep.getAsin()).isNull();
        verify(authors).saveAndFlush(keep);
    }

    @Test
    void badRequestsAreRefusedBeforeAnythingChanges() {
        assertThatThrownBy(() -> service.merge(1, List.of())).isInstanceOf(APIException.class);
        assertThatThrownBy(() -> service.merge(1, List.of(1L, 2L))).isInstanceOf(APIException.class);
        when(authors.findAllById(any())).thenReturn(List.of(keep));
        assertThatThrownBy(() -> service.merge(1, List.of(2L))).isInstanceOf(APIException.class);
        assertThatThrownBy(() -> service.dismiss(List.of(1L, 1L))).isInstanceOf(APIException.class);
        verifyNoInteractions(consolidate);
        verify(links, never()).save(any());
    }
}
