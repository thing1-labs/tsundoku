package org.booklore.tsundoku.authors;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.AuthorSearchResult;
import org.booklore.model.enums.AuthorMetadataSource;
import org.booklore.service.metadata.parser.AuthorParser;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogCache.Cached;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.booklore.tsundoku.discovery.CatalogLinkService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Hardcover as an author source for Grimmory's author pages: bio and photo.
 *
 * <p>Search results carry the Hardcover id ("hardcover:N") in the {@code asin} field, because that's
 * the field the Match tab sends back; {@code AuthorMetadataService} never stores it as an ASIN.
 * Quick Match goes through {@link #matchLibraryAuthor}, which uses the same author link as the
 * "All Books" tab (Hardcover ids on our books first, then a name search), not the bare name.
 */
@Slf4j
@Service
public class HardcoverAuthorParser implements AuthorParser {

    private final CatalogService catalog;
    private final CatalogLinkService links;

    public HardcoverAuthorParser(CatalogService catalog, CatalogLinkService links) {
        this.catalog = catalog;
        this.links = links;
    }

    @Override
    public List<AuthorSearchResult> searchAuthors(String name, String region) {
        try {
            // Search hits have no bio; show what they're known for, to tell same-named authors apart.
            // (Matching fetches the real profile.)
            return catalog.searchAuthors(name).value().authors().stream().limit(10).map(a -> {
                AuthorSearchResult r = toResult(a);
                if (r.getDescription() == null && !a.knownFor().isEmpty()) {
                    r.setDescription("Known for: " + String.join(", ", a.knownFor()));
                }
                return r;
            }).toList();
        } catch (CatalogUnavailableException e) {
            log.info("Hardcover author search unavailable: {}", e.reason());
            return List.of();
        }
    }

    @Override
    public AuthorSearchResult getAuthorByAsin(String id, String region) {
        if (HardcoverMapper.parseId(id).isEmpty()) {
            return null; // a real ASIN: not ours
        }
        try {
            return catalog.authorProfile(id).map(Cached::value).map(HardcoverAuthorParser::toResult).orElse(null);
        } catch (CatalogUnavailableException e) {
            log.info("Hardcover author lookup unavailable: {}", e.reason());
            return null;
        }
    }

    /** Name-only matching is left to the other sources; see {@link #matchLibraryAuthor}. */
    @Override
    public AuthorSearchResult quickSearch(String name, String region) {
        return null;
    }

    /** Hardcover's profile of a library author, if we can tell who they are and it has a bio or photo. */
    public Optional<AuthorSearchResult> matchLibraryAuthor(long authorId) {
        try {
            CatalogLinkService.Resolution link = links.author(authorId);
            if (!link.found()) {
                return Optional.empty();
            }
            return catalog.authorProfile(link.catalogId()).map(Cached::value)
                    .filter(HardcoverAuthorParser::hasInfo)
                    .map(HardcoverAuthorParser::toResult);
        } catch (CatalogUnavailableException e) {
            log.info("Hardcover unavailable for author {}: {}", authorId, e.reason());
            return Optional.empty();
        }
    }

    /** Someone picked this Hardcover author in the Match tab: the "All Books" tab follows that choice. */
    public void remember(long authorId, AuthorSearchResult chosen) {
        links.chooseAuthor(authorId, chosen.getAsin(), chosen.getName());
    }

    static boolean hasInfo(Catalog.Author a) {
        return (a.bio() != null && !a.bio().isBlank()) || (a.imageUrl() != null && !a.imageUrl().isBlank());
    }

    static AuthorSearchResult toResult(Catalog.Author a) {
        return AuthorSearchResult.builder()
                .source(AuthorMetadataSource.HARDCOVER)
                .asin(a.id())
                .name(a.name())
                .description(a.bio())
                .imageUrl(a.imageUrl())
                .build();
    }
}
