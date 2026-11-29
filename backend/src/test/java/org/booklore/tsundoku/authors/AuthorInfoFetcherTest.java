package org.booklore.tsundoku.authors;

import org.booklore.model.dto.AuthorSearchResult;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.model.enums.AuthorMetadataSource;
import org.booklore.repository.AuthorRepository;
import org.booklore.service.browse.AuthorPhotoIndex;
import org.booklore.service.metadata.parser.AudnexusAuthorParser;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.discovery.CatalogLinkService;
import org.booklore.tsundoku.state.TsundokuState;
import org.booklore.util.FileService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthorInfoFetcherTest {

    @Mock private AuthorRepository authors;
    @Mock private AuthorInfoQueries queries;
    @Mock private AuthorPhotoIndex photos;
    @Mock private CatalogLinkService links;
    @Mock private CatalogService catalog;
    @Mock private AudnexusAuthorParser audnexus;
    @Mock private FileService fileService;
    @Mock private TsundokuState state;
    @Mock private TransactionTemplate tx;
    @TempDir Path photosDir;

    private final Map<Long, AuthorEntity> db = new LinkedHashMap<>();
    private final Set<Long> withPhoto = new HashSet<>();
    private AuthorInfoFetcher fetcher;

    @BeforeEach
    void setUp() {
        when(authors.findAll()).thenAnswer(i -> new ArrayList<>(db.values()));
        when(authors.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(db.get(i.<Long>getArgument(0))));
        when(photos.authorIdsWithPhoto()).thenAnswer(i -> Set.copyOf(withPhoto));
        when(queries.newestId()).thenAnswer(i -> db.keySet().stream().max(Long::compare).orElse(null));
        when(queries.idsMissingDescription()).thenAnswer(i -> db.values().stream()
                .filter(a -> !a.isDescriptionLocked() && (a.getDescription() == null || a.getDescription().isBlank()))
                .map(AuthorEntity::getId).toList());
        when(queries.idsWithUnlockedPhoto()).thenAnswer(i -> db.values().stream()
                .filter(a -> !a.isPhotoLocked()).map(AuthorEntity::getId).toList());
        when(tx.execute(any())).thenAnswer(i -> i.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
        when(fileService.getAuthorThumbnailFile(anyLong())).thenAnswer(i -> photosDir.resolve(i.getArgument(0) + ".jpg").toString());
        doAnswer(i -> {
            Files.writeString(photosDir.resolve(i.getArgument(0) + ".jpg"), "x");
            return null;
        }).when(fileService).createAuthorThumbnailFromUrl(anyLong(), anyString());
        fetcher = new AuthorInfoFetcher(authors, queries, photos, links, catalog, audnexus, fileService, state, tx);
    }

    @AfterEach
    void tearDown() {
        fetcher.stop();
    }

    private AuthorEntity author(long id, String name) {
        AuthorEntity a = new AuthorEntity();
        a.setId(id);
        a.setName(name);
        db.put(id, a);
        return a;
    }

    private void linked(long id, String hardcoverId) {
        when(links.author(id)).thenReturn(new CatalogLinkService.Resolution(hardcoverId, "x", false));
    }

    private static Catalog.Author profile(String id, String bio, String image) {
        return new Catalog.Author(id, "x", bio, image, 3, List.of(), null);
    }

    private AuthorInfoFetcher.Progress runToEnd() throws InterruptedException {
        fetcher.startManual();
        for (int i = 0; i < 800 && fetcher.status().progress().running(); i++) { // up to 20 s on a busy runner
            Thread.sleep(25);
        }
        return fetcher.status().progress();
    }

    @Test
    void fillsOnlyWhatIsEmptyAndUnlocked() throws Exception {
        AuthorEntity written = author(1, "Will Wight");
        written.setDescription("Jarod's own words");
        AuthorEntity locked = author(2, "Andrew Rowe");
        locked.setPhotoLocked(true);
        author(3, "Brandon Sanderson");
        withPhoto.add(3L);
        linked(1, "hardcover:1");
        linked(2, "hardcover:2");
        linked(3, "hardcover:3");
        when(catalog.authorProfiles(any())).thenReturn(Map.of(
                "hardcover:1", profile("hardcover:1", "HC bio 1", "https://img/1.jpg"),
                "hardcover:2", profile("hardcover:2", "HC bio 2", "https://img/2.jpg"),
                "hardcover:3", profile("hardcover:3", "HC bio 3", "https://img/3.jpg")));

        AuthorInfoFetcher.Progress p = runToEnd();

        assertThat(written.getDescription()).isEqualTo("Jarod's own words");
        assertThat(locked.getDescription()).isEqualTo("HC bio 2");
        assertThat(db.get(3L).getDescription()).isEqualTo("HC bio 3");
        verify(fileService).createAuthorThumbnailFromUrl(1L, "https://img/1.jpg");
        verify(fileService, never()).createAuthorThumbnailFromUrl(eq(2L), anyString());
        verify(fileService, never()).createAuthorThumbnailFromUrl(eq(3L), anyString());
        assertThat(p.done()).isEqualTo(3);
        assertThat(p.updated()).isEqualTo(3);
        verifyNoInteractions(audnexus);
    }

    @Test
    void audibleOnlyWhenHardcoverDoesNotKnowTheAuthorAndOnlyForTheSameName() throws Exception {
        AuthorEntity same = author(1, "Matt Dinniman");
        AuthorEntity other = author(2, "J. Smith");
        when(links.author(anyLong())).thenReturn(new CatalogLinkService.Resolution(null, null, false));
        when(audnexus.quickSearch("Matt Dinniman", "us")).thenReturn(AuthorSearchResult.builder()
                .source(AuthorMetadataSource.AUDNEXUS).asin("B0AUD").name("Matt Dinniman").description("Audible bio").build());
        when(audnexus.quickSearch("J. Smith", "us")).thenReturn(AuthorSearchResult.builder()
                .source(AuthorMetadataSource.AUDNEXUS).asin("B0XX").name("Jane Smithers").description("wrong person").build());

        AuthorInfoFetcher.Progress p = runToEnd();

        assertThat(same.getDescription()).isEqualTo("Audible bio");
        assertThat(same.getAsin()).isEqualTo("B0AUD");
        assertThat(other.getDescription()).isNull();
        assertThat(other.getAsin()).isNull();
        assertThat(p.updated()).isEqualTo(1);
        assertThat(p.notFound()).isEqualTo(1);
    }

    private void audibleKnowsEveryone() {
        when(audnexus.quickSearch(anyString(), eq("us"))).thenAnswer(i -> AuthorSearchResult.builder()
                .source(AuthorMetadataSource.AUDNEXUS).name(i.getArgument(0)).description("Audible").build());
    }

    private static CatalogUnavailableException stop(CatalogUnavailableException.Reason reason) {
        return new CatalogUnavailableException(reason, "stopped", null);
    }

    // ---- hl-67n.24 item 11: a Hardcover stop does not hand the rest to Audible ----

    @Test
    void anExhaustedQuotaEndsTheRunAndLeavesTheRestForLater() throws Exception {
        author(1, "Matt Dinniman");
        author(2, "Will Wight");
        author(3, "Andrew Rowe");
        when(links.author(1L)).thenReturn(new CatalogLinkService.Resolution(null, null, false)); // not on Hardcover
        when(links.author(2L)).thenThrow(stop(CatalogUnavailableException.Reason.QUOTA_EXHAUSTED));
        audibleKnowsEveryone();

        AuthorInfoFetcher.Progress p = runToEnd();

        assertThat(db.get(1L).getDescription()).isEqualTo("Audible"); // Hardcover said no: Audible is right
        assertThat(db.get(2L).getDescription()).isNull();
        assertThat(db.get(3L).getDescription()).isNull();
        verify(links, never()).author(3L);
        verify(audnexus, never()).quickSearch(eq("Will Wight"), anyString());
        assertThat(p.hardcoverStopped()).isEqualTo(CatalogUnavailableException.Reason.QUOTA_EXHAUSTED);
        assertThat(p.done()).isEqualTo(1);
        assertThat(p.total()).isEqualTo(3);
        assertThat(p.running()).isFalse();
    }

    @Test
    void aStopWhileFetchingProfilesLeavesTheLinkedAuthorsAlone() throws Exception {
        author(1, "Will Wight");
        linked(1, "hardcover:1");
        when(catalog.authorProfiles(any())).thenThrow(stop(CatalogUnavailableException.Reason.KEY_REJECTED));
        audibleKnowsEveryone();

        AuthorInfoFetcher.Progress p = runToEnd();

        assertThat(db.get(1L).getDescription()).isNull();
        verifyNoInteractions(audnexus);
        assertThat(p.hardcoverStopped()).isEqualTo(CatalogUnavailableException.Reason.KEY_REJECTED);
    }

    @Test
    void withoutAHardcoverKeyAudibleIsTheSourceForEveryone() throws Exception {
        author(1, "Will Wight");
        author(2, "Matt Dinniman");
        when(links.author(anyLong())).thenThrow(stop(CatalogUnavailableException.Reason.NOT_CONFIGURED));
        audibleKnowsEveryone();

        AuthorInfoFetcher.Progress p = runToEnd();

        verify(links, times(1)).author(anyLong());
        assertThat(p.updated()).isEqualTo(2);
        assertThat(p.done()).isEqualTo(2);
    }

    // ---- hl-67n.24 items 12 and 13: small queries, and a mark that moves as authors are done ----

    @Test
    void theIdleStatusAndTheSweepNeverLoadEveryAuthor() {
        author(1, "Will Wight").setDescription("bio");
        author(2, "Matt Dinniman");
        withPhoto.add(1L);
        when(state.getLong(AuthorInfoFetcher.WATERMARK)).thenReturn(Optional.of(5L));

        assertThat(fetcher.status().missing()).isEqualTo(1);
        fetcher.sweepNewAuthors();

        verify(authors, never()).findAll();
    }

    @Test
    void aRunStoppedMidwayMovesTheMarkOnlyPastFinishedChunks() throws Exception {
        for (long id = 1; id <= 30; id++) {
            author(id, "Author " + id);
        }
        when(state.getLong(AuthorInfoFetcher.WATERMARK)).thenReturn(Optional.of(0L));
        when(links.author(anyLong())).thenAnswer(i -> {
            if (i.<Long>getArgument(0) == 27L) {
                throw stop(CatalogUnavailableException.Reason.QUOTA_EXHAUSTED);
            }
            return new CatalogLinkService.Resolution(null, null, false);
        });

        fetcher.sweepNewAuthors();
        for (int i = 0; i < 800 && fetcher.status().progress().running(); i++) { // up to 20 s on a busy runner
            Thread.sleep(25);
        }

        verify(state).set(AuthorInfoFetcher.WATERMARK, "25"); // first chunk of 25 finished
        verify(state, never()).set(AuthorInfoFetcher.WATERMARK, "30");
    }

    @Test
    void aCompleteRunMovesTheMarkToTheNewestAuthor() throws Exception {
        author(1, "Will Wight");
        author(2, "Matt Dinniman").setDescription("bio");
        withPhoto.add(2L); // nothing missing for 2, but the mark still ends past it
        when(state.getLong(AuthorInfoFetcher.WATERMARK)).thenReturn(Optional.of(0L));
        when(links.author(anyLong())).thenReturn(new CatalogLinkService.Resolution(null, null, false));

        fetcher.sweepNewAuthors();
        for (int i = 0; i < 800 && fetcher.status().progress().running(); i++) { // up to 20 s on a busy runner
            Thread.sleep(25);
        }

        verify(state).set(AuthorInfoFetcher.WATERMARK, "2");
    }

    @Test
    void theFirstSweepOnlyMarksWhereItStartsThenNewAuthorsAreFetched() throws Exception {
        author(1, "Old Author");
        when(state.getLong(AuthorInfoFetcher.WATERMARK)).thenReturn(Optional.empty());

        fetcher.sweepNewAuthors();

        verify(state).set(AuthorInfoFetcher.WATERMARK, "1");
        verifyNoInteractions(links, audnexus);

        author(2, "New Author");
        when(state.getLong(AuthorInfoFetcher.WATERMARK)).thenReturn(Optional.of(1L));
        when(links.author(anyLong())).thenReturn(new CatalogLinkService.Resolution(null, null, false));
        fetcher.sweepNewAuthors();
        for (int i = 0; i < 800 && fetcher.status().progress().running(); i++) { // up to 20 s on a busy runner
            Thread.sleep(25);
        }

        verify(links).author(2L);
        verify(links, never()).author(1L);
        verify(state, atLeastOnce()).set(AuthorInfoFetcher.WATERMARK, "2");
        assertThat(fetcher.status().progress().trigger()).isEqualTo(AuthorInfoFetcher.Trigger.AUTOMATIC);
    }
}
