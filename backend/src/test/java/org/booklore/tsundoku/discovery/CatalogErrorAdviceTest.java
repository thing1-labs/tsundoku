package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.booklore.tsundoku.matching.BookMatchController;
import org.booklore.tsundoku.matching.BookMatchService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.lang.reflect.Method;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CatalogErrorAdviceTest {

    /** Fix Match used to answer a spent quota with a generic 500: the advice only named two controllers. */
    @Test
    void aProviderFailureInFixMatchIsA503TheUiCanExplain() throws Exception {
        BookMatchService matches = mock(BookMatchService.class);
        when(matches.match(anyLong(), anyString())).thenThrow(new CatalogUnavailableException(Reason.QUOTA_EXHAUSTED,
                "Hardcover's daily request quota is used up", Instant.parse("2026-11-17T00:00:00Z")));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new BookMatchController(matches))
                .setControllerAdvice(new CatalogErrorAdvice()).build();

        mvc.perform(put("/api/v1/tsundoku/books/7/match").contentType(MediaType.APPLICATION_JSON).content("{\"catalogId\":\"hardcover:1\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.reason").value("QUOTA_EXHAUSTED"));
    }

    /** With upstream's catch-all handler also registered, and registered first, the catalogue error still wins. */
    @Test
    void aMissingKeyIsA503EvenNextToUpstreamsCatchAllHandler() throws Exception {
        BookMatchService matches = mock(BookMatchService.class);
        when(matches.match(anyLong(), anyString())).thenThrow(new CatalogUnavailableException(Reason.NOT_CONFIGURED,
                "Hardcover is not set up (Settings → Metadata → Hardcover)", null));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new BookMatchController(matches))
                .setControllerAdvice(new org.booklore.exception.GlobalExceptionHandler(), new CatalogErrorAdvice()).build();

        mvc.perform(put("/api/v1/tsundoku/books/7/match").contentType(MediaType.APPLICATION_JSON).content("{\"catalogId\":\"hardcover:1\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.reason").value("NOT_CONFIGURED"));
    }

    @Test
    void theAdviceCoversTheWholeTsundokuPackage() {
        assertThat(CatalogErrorAdvice.class.getAnnotation(RestControllerAdvice.class).basePackages())
                .containsExactly("org.booklore.tsundoku");
        assertThat(BookMatchController.class.getPackageName()).startsWith("org.booklore.tsundoku");
        assertThat(BookMatchController.class.isAnnotationPresent(RestController.class)).isTrue();
    }

    /**
     * Linking an author or series calls the catalogue, which can wait many seconds. Inside a
     * transaction that would hold one of the pool's five database connections the whole time.
     */
    @Test
    void linkingDoesNotHoldADatabaseTransactionWhileItCallsTheCatalogue() throws Exception {
        assertThat(CatalogLinkService.class.isAnnotationPresent(Transactional.class)).isFalse();
        for (Method m : new Method[]{CatalogLinkService.class.getMethod("author", long.class),
                CatalogLinkService.class.getMethod("series", String.class, java.util.Optional.class)}) {
            assertThat(m.isAnnotationPresent(Transactional.class)).as(m.getName()).isFalse();
        }
    }
}
