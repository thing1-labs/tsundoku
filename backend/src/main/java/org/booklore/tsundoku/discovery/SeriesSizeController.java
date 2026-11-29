package org.booklore.tsundoku.discovery;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Series sizes for the series cards (hl-67n.37). POST because a library can have a few hundred
 * series names, too many for a query string. Only public catalogue counts come back.
 */
@Tag(name = "Tsundoku: series sizes")
@RestController
@RequestMapping("/api/v1/tsundoku/series-sizes")
@RequiredArgsConstructor
public class SeriesSizeController {

    private final SeriesSizes sizes;

    public record Request(@NotNull @Size(max = SeriesSizes.MAX_NAMES) List<@Size(max = 512) String> names) {
    }

    @Operation(summary = "Number of main books in each linked series, from the catalogue cache")
    @PostMapping
    public Map<String, Integer> sizes(@Valid @RequestBody Request request) {
        return sizes.sizes(request.names());
    }
}
