package org.booklore.tsundoku.security;

import org.booklore.config.AppProperties;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.controller.AuthenticationController;
import org.booklore.exception.APIException;
import org.booklore.model.dto.AccessTokenDto;
import org.booklore.model.dto.request.RefreshTokenRequest;
import org.booklore.repository.UserRepository;
import org.booklore.service.user.UserProvisioningService;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import jakarta.servlet.http.Cookie;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** hl-67n.14: the web app's 30-day refresh token is an HttpOnly cookie, usable only from this server's own pages. */
class RefreshCookieTest {

    private static AccessTokenDto tokens() {
        return AccessTokenDto.builder().accessToken("access").refreshToken("refresh-jwt").expires(7200L).build();
    }

    @Test
    void theWebAppGetsTheRefreshTokenAsAnHttpOnlyCookieOnly() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader(RefreshCookie.MODE_HEADER, "cookie");

        ResponseEntity<AccessTokenDto> res = RefreshCookie.deliver(tokens(), req);

        assertThat(res.getBody().getRefreshToken()).isNull();
        assertThat(res.getBody().getAccessToken()).isEqualTo("access");
        String cookie = res.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(cookie).startsWith("tsundoku_refresh=refresh-jwt").contains("HttpOnly").contains("SameSite=Strict")
                .contains("Path=/api/v1/auth").doesNotContain("Secure");
    }

    @Test
    void overHttpsTheCookieIsSecure() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setSecure(true);
        req.addHeader(RefreshCookie.MODE_HEADER, "cookie");

        assertThat(RefreshCookie.deliver(tokens(), req).getHeaders().getFirst(HttpHeaders.SET_COOKIE)).contains("Secure");
    }

    @Test
    void otherClientsKeepTheTokenInTheBody() {
        // native apps (OIDC app redirect) and scripts, as upstream
        ResponseEntity<AccessTokenDto> res = RefreshCookie.deliver(tokens(), new MockHttpServletRequest());

        assertThat(res.getBody().getRefreshToken()).isEqualTo("refresh-jwt");
        assertThat(res.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
        assertThat(RefreshCookie.deliver(tokens(), null).getBody().getRefreshToken()).isEqualTo("refresh-jwt");
    }

    @Test
    void clearingExpiresTheCookie() {
        assertThat(RefreshCookie.clear(new MockHttpServletRequest())).startsWith("tsundoku_refresh=;").contains("Max-Age=0");
    }

    @Test
    void theBodyWinsOverTheCookie() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setCookies(new Cookie(RefreshCookie.NAME, "from-cookie"));

        assertThat(RefreshCookie.from("from-body", req)).isEqualTo("from-body");
        assertThat(RefreshCookie.from(" ", req)).isEqualTo("from-cookie");
        assertThat(RefreshCookie.from(null, new MockHttpServletRequest())).isNull();
    }

    @Test
    void onlyThisServerOrAnOriginListedByNameMayUseTheCookie() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.setScheme("https");
        req.setServerName("books.example.org");
        req.setServerPort(443);

        assertThat(RefreshCookie.isTrustedOrigin(req, "*")).isTrue(); // no Origin header

        req.addHeader("Origin", "https://books.example.org");
        assertThat(RefreshCookie.isTrustedOrigin(req, "*")).isTrue();

        MockHttpServletRequest sibling = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        sibling.setScheme("https");
        sibling.setServerName("books.example.org");
        sibling.setServerPort(443);
        sibling.addHeader("Origin", "https://other-app.example.org"); // same site, so SameSite alone would let it through
        assertThat(RefreshCookie.isTrustedOrigin(sibling, "*")).isFalse();
        assertThat(RefreshCookie.isTrustedOrigin(sibling, "")).isFalse();
        assertThat(RefreshCookie.isTrustedOrigin(sibling, "https://other-app.example.org/, https://x.example.org")).isTrue();
    }

    @Test
    void theCookieLivesAsLongAsTheTokenOrThirtyDays() {
        assertThat(RefreshCookie.lifetime("not-a-jwt")).isEqualTo(Duration.ofDays(30));
    }

    @Test
    void refreshFromAnotherOriginWithOnlyTheCookieIsRefused() {
        AuthenticationService auth = mock(AuthenticationService.class);
        Environment env = mock(Environment.class);
        when(env.getProperty("app.cors.allowed-origins")).thenReturn("*");
        AuthenticationController controller = new AuthenticationController(mock(AppProperties.class), mock(UserProvisioningService.class),
                auth, mock(UserRepository.class), env);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        req.setServerName("192.168.1.20");
        req.setServerPort(6060);
        req.setCookies(new Cookie(RefreshCookie.NAME, "refresh-jwt"));
        req.addHeader("Origin", "http://192.168.1.20:8080");

        assertThatThrownBy(() -> controller.refreshToken(null, req)).isInstanceOf(APIException.class);
        verify(auth, never()).refreshToken(anyString());

        MockHttpServletRequest own = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        own.setServerName("192.168.1.20");
        own.setServerPort(6060);
        own.setCookies(new Cookie(RefreshCookie.NAME, "refresh-jwt"));
        own.addHeader("Origin", "http://192.168.1.20:6060");
        controller.refreshToken(null, own);
        verify(auth).refreshToken("refresh-jwt");

        RefreshTokenRequest body = new RefreshTokenRequest();
        body.setRefreshToken("body-jwt");
        controller.refreshToken(body, req); // an explicit token is not a cookie: no origin rule, as upstream
        verify(auth).refreshToken("body-jwt");
    }
}
