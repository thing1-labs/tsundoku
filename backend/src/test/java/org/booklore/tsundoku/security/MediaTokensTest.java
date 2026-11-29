package org.booklore.tsundoku.security;

import jakarta.servlet.FilterChain;
import org.booklore.config.security.JwtUtils;
import org.booklore.config.security.filter.QueryParameterJwtFilter;
import org.booklore.mapper.custom.BookLoreUserTransformer;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.entity.BookLoreUserEntity;
import org.booklore.repository.UserRepository;
import org.booklore.service.security.JwtSecretService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** hl-67n.14: links carry a media-only token; the API token never works from a URL. */
class MediaTokensTest {

    private final JwtSecretService secrets = mock(JwtSecretService.class);
    private final JwtUtils jwt = new JwtUtils(secrets);
    private final MediaTokens media = new MediaTokens(jwt);
    private final UserRepository users = mock(UserRepository.class);
    private final BookLoreUserTransformer transformer = mock(BookLoreUserTransformer.class);
    private final QueryParameterJwtFilter filter = new QueryParameterJwtFilter(jwt, users, transformer, media);
    private final BookLoreUserEntity reader = BookLoreUserEntity.builder().id(7L).username("reader").build();

    @BeforeEach
    void setUp() {
        when(secrets.getSecret()).thenReturn("0123456789abcdef0123456789abcdef-test-secret");
        jwt.init();
        when(users.findByIdWithDetails(anyLong())).thenReturn(Optional.of(reader));
        when(transformer.toDTO(any())).thenReturn(BookLoreUser.builder().id(7L).username("reader").build());
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aMediaTokenIsNotAnApiToken() {
        String token = media.issue(reader);

        assertThat(media.isValid(token)).isTrue();
        assertThat(jwt.validateAccessToken(token)).isFalse();
    }

    @Test
    void anApiTokenIsNotAMediaToken() {
        assertThat(media.isValid(jwt.generateAccessToken(reader))).isFalse();
        assertThat(media.isValid(null)).isFalse();
        assertThat(media.isValid("not-a-token")).isFalse();
    }

    @Test
    void aLinkWithAMediaTokenSignsTheReaderIn() throws Exception {
        assertThat(signedIn("GET", "token", media.issue(reader))).isTrue();
    }

    @Test
    void theEpubReaderMaySendItInTheHeader() throws Exception {
        assertThat(signedIn("GET", "header", media.issue(reader))).isTrue();
    }

    @Test
    void anApiTokenInALinkIsRefused() throws Exception {
        assertThat(signedIn("GET", "token", jwt.generateAccessToken(reader))).isFalse();
    }

    @Test
    void aMediaTokenOnlyReads() throws Exception {
        assertThat(signedIn("POST", "token", media.issue(reader))).isFalse();
        assertThat(signedIn("DELETE", "token", media.issue(reader))).isFalse();
        assertThat(signedIn("HEAD", "token", media.issue(reader))).isTrue();
    }

    private boolean signedIn(String method, String where, String token) throws Exception {
        SecurityContextHolder.clearContext();
        MockHttpServletRequest req = new MockHttpServletRequest(method, "/api/v1/media/book/1/cover");
        if (where.equals("token")) {
            req.setParameter("token", token);
        } else {
            req.addHeader("Authorization", "Bearer " + token);
        }
        boolean[] seen = {false};
        FilterChain chain = (rq, rs) -> seen[0] = SecurityContextHolder.getContext().getAuthentication() != null;
        filter.doFilter(req, new MockHttpServletResponse(), chain);
        return seen[0];
    }
}
