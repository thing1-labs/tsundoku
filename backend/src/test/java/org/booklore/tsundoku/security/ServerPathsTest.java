package org.booklore.tsundoku.security;

import org.booklore.config.security.SecurityUtil;
import org.booklore.model.dto.BookFile;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ServerPathsTest {

    private final BookFile file = BookFile.builder().id(1L).fileName("Dune.epub")
            .filePath("/books/Frank Herbert/Dune.epub").fileSubPath("Frank Herbert").build();

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private String json() {
        return JsonMapper.builder().findAndAddModules().build().writeValueAsString(file);
    }

    private void request(boolean admin, boolean manages) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        SecurityUtil security = mock(SecurityUtil.class);
        when(security.isAdmin()).thenReturn(admin);
        when(security.canManageLibrary()).thenReturn(manages);
        new ServerPaths(security).beforeBodyWrite(null, null, null, null, null, null);
    }

    @Test
    void thoseWhoManageTheLibrarySeeThePath() {
        request(false, true);
        assertThat(json()).contains("/books/Frank Herbert/Dune.epub").contains("\"fileSubPath\":\"Frank Herbert\"");
        request(true, false);
        assertThat(json()).contains("/books/Frank Herbert/Dune.epub");
    }

    @Test
    void othersGetTheNameOnly() {
        request(false, false);
        assertThat(json()).contains("\"filePath\":\"Dune.epub\"").doesNotContain("Frank Herbert");
    }

    @Test
    void outsideAnAnswerThePathIsHidden() {
        assertThat(json()).doesNotContain("Frank Herbert");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        assertThat(json()).as("a message pushed during a request").doesNotContain("Frank Herbert");
    }
}
