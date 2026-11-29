package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.discovery.DiscoveryDtos.Problem;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Provider failures with nothing cached become a 503 the UI can explain ("key rejected",
 * "quota used up until 00:00 UTC"), not a generic error. Applies to every Tsundoku controller.
 * <p>
 * Ordered first: upstream's {@code GlobalExceptionHandler} handles {@code Exception}, and between
 * two unordered advices Spring may ask it first, which turned "Hardcover is not set up" into a
 * bare 500 on an install without a key (hl-67n.42, found in the install test 11-28).
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "org.booklore.tsundoku")
public class CatalogErrorAdvice {

    @ExceptionHandler(CatalogUnavailableException.class)
    public ResponseEntity<Problem> unavailable(CatalogUnavailableException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new Problem(e.reason().name(), e.getMessage(), e.retryAfter()));
    }
}
