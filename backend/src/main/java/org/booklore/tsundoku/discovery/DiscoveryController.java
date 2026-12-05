package org.booklore.tsundoku.discovery;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.discovery.DiscoveryDtos.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Tsundoku F2: browse every book by an author or in a series, owned or not, and search the catalogue. */
@Tag(name = "Tsundoku: discovery", description = "Authors, series and books from the catalogue (Hardcover), marked owned/wanted")
@RequestMapping("/api/v1/tsundoku/discover")
@Validated
@RestController
@RequiredArgsConstructor
public class DiscoveryController {

    private static final String MANAGE = "@securityUtil.canManageLibrary() or @securityUtil.isAdmin()";

    private final DiscoveryService discovery;
    private final CatalogLinkService links;
    private final NotASeriesService notASeries;

    @Operation(summary = "Catalogue provider status: configured, daily quota left")
    @GetMapping("/status")
    public ResponseEntity<Status> status() {
        return ResponseEntity.ok(discovery.status());
    }

    @Operation(summary = "Search authors, series and books in the catalogue")
    @GetMapping("/search")
    public ResponseEntity<SearchPage> search(@RequestParam("q") String query) {
        return ResponseEntity.ok(discovery.search(query));
    }

    @Operation(summary = "Every book by a catalogue author, grouped by series")
    @GetMapping("/authors/{catalogId}")
    public ResponseEntity<AuthorPage> author(@PathVariable String catalogId,
            @RequestParam(value = "language", required = false) String language,
            @RequestParam(value = "international", required = false) Boolean international) {
        return ResponseEntity.ok(discovery.catalogAuthor(catalogId, language, international));
    }

    @Operation(summary = "Every book by a library author (found in the catalogue by name or by our books' ids)")
    @GetMapping("/library-authors/{authorId}")
    public ResponseEntity<AuthorPage> libraryAuthor(@PathVariable long authorId,
            @RequestParam(value = "language", required = false) String language,
            @RequestParam(value = "international", required = false) Boolean international) {
        return ResponseEntity.ok(discovery.localAuthor(authorId, language, international));
    }

    @Operation(summary = "Catalogue authors with this library author's name, to fix a wrong match")
    @GetMapping("/library-authors/{authorId}/candidates")
    @PreAuthorize(MANAGE)
    public ResponseEntity<List<Catalog.Author>> authorCandidates(@PathVariable long authorId) {
        return ResponseEntity.ok(links.authorCandidates(authorId));
    }

    @Operation(summary = "Set which catalogue author a library author is")
    @PutMapping("/library-authors/{authorId}/link")
    @PreAuthorize(MANAGE)
    public ResponseEntity<AuthorPage> linkAuthor(@PathVariable long authorId, @RequestBody @Valid LinkRequest request) {
        links.chooseAuthor(authorId, request.catalogId(), request.catalogName());
        return ResponseEntity.ok(discovery.localAuthor(authorId));
    }

    @Operation(summary = "Every book in a catalogue series, in reading order")
    @GetMapping("/series/{catalogId}")
    public ResponseEntity<SeriesPage> series(@PathVariable String catalogId,
            @RequestParam(value = "language", required = false) String language,
            @RequestParam(value = "international", required = false) Boolean international) {
        return ResponseEntity.ok(discovery.catalogSeries(catalogId, language, international));
    }

    @Operation(summary = "Every book in a library series (found in the catalogue by name and author)")
    @GetMapping("/library-series")
    public ResponseEntity<SeriesPage> librarySeries(@RequestParam("name") String name,
            @RequestParam(value = "language", required = false) String language,
            @RequestParam(value = "international", required = false) Boolean international) {
        return ResponseEntity.ok(discovery.localSeries(name, language, international));
    }

    @Operation(summary = "Catalogue series a library series may be, to pick from when none matched")
    @GetMapping("/library-series/candidates")
    @PreAuthorize(MANAGE)
    public ResponseEntity<List<Catalog.Series>> seriesCandidates(@RequestParam("name") String name) {
        return ResponseEntity.ok(discovery.seriesCandidates(name));
    }

    @Operation(summary = "Set which catalogue series a library series is")
    @PutMapping("/library-series/link")
    @PreAuthorize(MANAGE)
    public ResponseEntity<SeriesPage> linkSeries(@RequestParam("name") String name, @RequestBody @Valid LinkRequest request) {
        links.chooseSeries(name, request.catalogId(), request.catalogName());
        return ResponseEntity.ok(discovery.localSeries(name));
    }

    @Operation(summary = "Not a series: clear a library series from its books and lock the field (hl-67n.60)")
    @PutMapping("/library-series/not-a-series")
    @PreAuthorize("@securityUtil.canEditMetadata() or @securityUtil.isAdmin()")
    public ResponseEntity<Map<String, Integer>> notASeries(@RequestParam("name") String name) {
        return ResponseEntity.ok(Map.of("cleared", notASeries.clearForCurrentUser(name)));
    }

    @Operation(summary = "A catalogue book with all its editions (ebook, audiobook, print)")
    @GetMapping("/books/{catalogId}")
    public ResponseEntity<BookPage> book(@PathVariable String catalogId) {
        return ResponseEntity.ok(discovery.book(catalogId));
    }
}
