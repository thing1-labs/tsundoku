package org.booklore.tsundoku.authors;

import org.booklore.config.security.service.AuthenticationService;
import org.booklore.model.dto.AuthorDetails;
import org.booklore.model.dto.AuthorSearchResult;
import org.booklore.model.dto.request.AuthorMatchRequest;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.model.enums.AuthorMetadataSource;
import org.booklore.repository.AuthorRepository;
import org.booklore.service.AuthorMetadataService;
import org.booklore.service.appsettings.AppSettingService;
import org.booklore.service.audit.AuditService;
import org.booklore.service.metadata.DuckDuckGoCoverService;
import org.booklore.service.metadata.parser.AuthorParser;
import org.booklore.util.FileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Hardcover inside Grimmory's own author matching (Quick Match, the Match tab). */
@ExtendWith(MockitoExtension.class)
class HardcoverAuthorSourceTest {

    @Mock private AuthorRepository authorRepository;
    @Mock private AuthorParser audnexus;
    @Mock private HardcoverAuthorParser hardcover;
    @Mock private LinkedAuthors linkedAuthors;
    @Mock private AuditService auditService;
    @Mock private FileService fileService;
    @Mock private DuckDuckGoCoverService duckDuckGo;
    @Mock private AuthenticationService authenticationService;
    @Mock private AppSettingService appSettingService;

    private AuthorMetadataService service;
    private AuthorEntity author;

    @BeforeEach
    void setUp() {
        Map<AuthorMetadataSource, AuthorParser> parsers = new LinkedHashMap<>();
        parsers.put(AuthorMetadataSource.HARDCOVER, hardcover);
        parsers.put(AuthorMetadataSource.AUDNEXUS, audnexus);
        service = new AuthorMetadataService(authorRepository, parsers, hardcover, linkedAuthors, auditService, fileService,
                duckDuckGo, authenticationService, appSettingService);
        author = new AuthorEntity();
        author.setId(7L);
        author.setName("Will Wight");
        author.setAsin("B00OLD");
        when(authorRepository.findById(7L)).thenReturn(Optional.of(author));
    }

    private static AuthorSearchResult fromHardcover() {
        return AuthorSearchResult.builder().source(AuthorMetadataSource.HARDCOVER).asin("hardcover:235980")
                .name("Will Wight").description("Author of Cradle.").imageUrl("https://img/hc.jpg").build();
    }

    @Test
    void quickMatchUsesTheHardcoverLinkFirstAndKeepsTheAsin() {
        when(hardcover.matchLibraryAuthor(7L)).thenReturn(Optional.of(fromHardcover()));
        when(linkedAuthors.hardcoverId(7L)).thenReturn("hardcover:235980");

        AuthorDetails details = service.quickMatchAuthor(7L, "us");

        assertThat(author.getDescription()).isEqualTo("Author of Cradle.");
        assertThat(author.getAsin()).isEqualTo("B00OLD");
        assertThat(details.getHardcoverId()).isEqualTo("hardcover:235980");
        verify(fileService).createAuthorThumbnailFromUrl(7L, "https://img/hc.jpg");
        verifyNoInteractions(audnexus);
    }

    @Test
    void quickMatchFallsBackToAudibleWhenHardcoverHasNothing() {
        when(hardcover.matchLibraryAuthor(7L)).thenReturn(Optional.empty());
        when(audnexus.quickSearch("Will Wight", "us")).thenReturn(AuthorSearchResult.builder()
                .source(AuthorMetadataSource.AUDNEXUS).asin("B00NEW").name("Will Wight").description("From Audible").build());

        service.quickMatchAuthor(7L, "us");

        assertThat(author.getAsin()).isEqualTo("B00NEW");
        assertThat(author.getDescription()).isEqualTo("From Audible");
        verify(hardcover, never()).quickSearch(anyString(), anyString());
    }

    @Test
    void choosingAHardcoverAuthorInTheMatchTabIsRemembered() {
        AuthorSearchResult chosen = fromHardcover();
        when(hardcover.getAuthorByAsin("hardcover:235980", "us")).thenReturn(chosen);
        when(authorRepository.save(any(AuthorEntity.class))).thenAnswer(i -> i.getArgument(0));
        AuthorMatchRequest request = new AuthorMatchRequest();
        request.setSource(AuthorMetadataSource.HARDCOVER);
        request.setAsin("hardcover:235980");
        request.setRegion("us");

        service.matchAuthor(7L, request);

        verify(hardcover).remember(7L, chosen);
        assertThat(author.getAsin()).isEqualTo("B00OLD");
        assertThat(author.getDescription()).isEqualTo("Author of Cradle.");
    }
}
