package org.booklore.tsundoku.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** hl-67n.14: OPDS, Komga and KOReader logins get the same failed-attempt limit as the web login. */
class DeviceLoginThrottleFilterTest {

    private final CredentialThrottle throttle = new CredentialThrottle();
    private final AtomicInteger reachedTheApp = new AtomicInteger();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    /** A chain that signs the caller in only when the password is right. */
    private FilterChain chain(String rightPassword) {
        return (req, res) -> {
            reachedTheApp.incrementAndGet();
            String sent = ((MockHttpServletRequest) req).getHeader("x-test-password");
            if (rightPassword.equals(sent)) {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken("reader", null, List.of()));
            } else {
                SecurityContextHolder.clearContext();
                ((MockHttpServletResponse) res).setStatus(401);
            }
        };
    }

    private MockHttpServletResponse opds(String ip, String user, String password) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/opds/catalog");
        req.setRemoteAddr(ip);
        req.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8)));
        req.addHeader("x-test-password", password);
        MockHttpServletResponse res = new MockHttpServletResponse();
        SecurityContextHolder.clearContext();
        DeviceLoginThrottleFilter.basic(throttle, "opds").doFilter(req, res, chain("right"));
        return res;
    }

    @Test
    void fiveWrongPasswordsBlockTheSixthTryEvenWithTheRightOne() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(opds("10.0.0.9", "reader", "wrong" + i).getStatus()).isEqualTo(401);
        }
        MockHttpServletResponse sixth = opds("10.0.0.9", "reader", "right");

        assertThat(sixth.getStatus()).isEqualTo(429);
        assertThat(sixth.getHeader("Retry-After")).isEqualTo("900");
        assertThat(reachedTheApp).hasValue(5);
    }

    @Test
    void theUserNameIsBlockedFromAnotherAddressToo() throws Exception {
        for (int i = 0; i < 5; i++) {
            opds("10.0.0." + i, "reader", "wrong");
        }

        assertThat(opds("10.0.0.200", "reader", "right").getStatus()).isEqualTo(429);
        assertThat(opds("10.0.0.200", "someone-else", "right").getStatus()).isEqualTo(200);
    }

    @Test
    void aRightPasswordClearsEarlierFailures() throws Exception {
        for (int i = 0; i < 4; i++) {
            opds("10.0.0.9", "reader", "wrong");
        }
        assertThat(opds("10.0.0.9", "reader", "right").getStatus()).isEqualTo(200);

        for (int i = 0; i < 4; i++) {
            opds("10.0.0.9", "reader", "wrong");
        }
        assertThat(opds("10.0.0.9", "reader", "right").getStatus()).isEqualTo(200);
    }

    @Test
    void eachKindOfLoginCountsSeparately() {
        for (int i = 0; i < 5; i++) {
            throttle.failed("koreader", "10.0.0.9", "reader");
        }

        assertThat(throttle.isBlocked("koreader", "10.0.0.9", "reader")).isTrue();
        assertThat(throttle.isBlocked("opds", "10.0.0.9", "reader")).isFalse();
    }

    @Test
    void requestsWithoutCredentialsAreNotCounted() throws Exception {
        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/opds/catalog");
            req.setRemoteAddr("10.0.0.9");
            DeviceLoginThrottleFilter.basic(throttle, "opds").doFilter(req, new MockHttpServletResponse(), chain("right"));
        }

        assertThat(throttle.isBlocked("opds", "10.0.0.9", null)).isFalse();
    }

    @Test
    void koreaderNamesTheUserInAHeader() throws Exception {
        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/koreader/users/auth");
            req.setRemoteAddr("10.0.0." + i);
            req.addHeader("x-auth-user", "reader");
            req.addHeader("x-auth-key", "0000");
            DeviceLoginThrottleFilter.koreader(throttle).doFilter(req, new MockHttpServletResponse(), chain("right"));
        }

        assertThat(throttle.isBlocked("koreader", "10.0.0.99", "reader")).isTrue();
    }

    @Test
    void basicUserName() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString("a:b:c".getBytes(StandardCharsets.UTF_8)));
        assertThat(DeviceLoginThrottleFilter.basicUsername(req)).isEqualTo("a");

        MockHttpServletRequest bearer = new MockHttpServletRequest();
        bearer.addHeader("Authorization", "Bearer x");
        assertThat(DeviceLoginThrottleFilter.basicUsername(bearer)).isNull();
    }
}
