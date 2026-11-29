package org.booklore.tsundoku.security;

import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.booklore.model.dto.AccessTokenDto;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * The 30-day refresh token lives in a cookie page scripts cannot read (hl-67n.14). Upstream gave it
 * to the web app, which kept it in localStorage, where any injected script could take it and stay
 * signed in for a month. The cookie is HttpOnly, SameSite=Strict, Secure on HTTPS, and only sent
 * to the auth endpoints.
 *
 * <p>SameSite stops other sites, but not other origins on the same site (another app on the same
 * host or a sibling subdomain), and upstream's CORS default allows any origin with credentials. So
 * the endpoints that use the cookie also refuse a request whose Origin is neither this server nor
 * one listed in app.cors.allowed-origins.
 *
 * <p>Opt-in: the web app asks for the cookie with the {@value #MODE_HEADER} header. Other clients
 * (native apps via the OIDC app-redirect flow, scripts) keep getting the token in the body, as upstream.
 */
public final class RefreshCookie {

    public static final String NAME = "tsundoku_refresh";
    public static final String MODE_HEADER = "X-Tsundoku-Session";
    static final String PATH = "/api/v1/auth";

    private RefreshCookie() {
    }

    /** The request being served, or null outside one (tests, background logins). */
    public static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest() : null;
    }

    public static boolean wanted(HttpServletRequest request) {
        return request != null && "cookie".equalsIgnoreCase(request.getHeader(MODE_HEADER));
    }

    /**
     * The login or refresh answer for this client: for the web app the refresh token moves out of
     * the body into the cookie; anyone else gets the body unchanged.
     */
    public static ResponseEntity<AccessTokenDto> deliver(AccessTokenDto tokens, HttpServletRequest request) {
        if (!wanted(request) || tokens.getRefreshToken() == null) {
            return ResponseEntity.ok(tokens);
        }
        String cookie = set(tokens.getRefreshToken(), request);
        tokens.setRefreshToken(null);
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie).body(tokens);
    }

    public static String set(String refreshToken, HttpServletRequest request) {
        return ResponseCookie.from(NAME, refreshToken)
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(lifetime(refreshToken))
                .build().toString();
    }

    public static String clear(HttpServletRequest request) {
        return ResponseCookie.from(NAME, "")
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Strict")
                .path(PATH)
                .maxAge(0)
                .build().toString();
    }

    public static String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        return Arrays.stream(cookies)
                .filter(c -> NAME.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank())
                .map(Cookie::getValue)
                .findFirst().orElse(null);
    }

    /** The token from the request body (older clients and the one-time move from localStorage), else the cookie. */
    public static String from(String bodyToken, HttpServletRequest request) {
        return bodyToken != null && !bodyToken.isBlank() ? bodyToken : read(request);
    }

    /**
     * True when the request has no Origin (not a browser cross-origin call), comes from this server's
     * own origin, or from an origin the admin listed explicitly. A wildcard list does not count.
     */
    public static boolean isTrustedOrigin(HttpServletRequest request, String allowedOrigins) {
        String origin = request.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            return true;
        }
        String o = normalise(origin);
        if (o.equals(normalise(ownOrigin(request)))) {
            return true;
        }
        if (allowedOrigins == null || allowedOrigins.isBlank()) {
            return false;
        }
        return Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(a -> !a.isEmpty() && !a.contains("*"))
                .map(RefreshCookie::normalise)
                .anyMatch(o::equals);
    }

    static String ownOrigin(HttpServletRequest request) {
        String scheme = request.getScheme();
        int port = request.getServerPort();
        boolean defaultPort = ("http".equalsIgnoreCase(scheme) && port == 80) || ("https".equalsIgnoreCase(scheme) && port == 443) || port <= 0;
        return scheme + "://" + request.getServerName() + (defaultPort ? "" : ":" + port);
    }

    private static String normalise(String origin) {
        String o = origin.trim().toLowerCase(Locale.ROOT);
        while (o.endsWith("/")) {
            o = o.substring(0, o.length() - 1);
        }
        return o.replaceFirst("^http://([^/]+):80$", "http://$1").replaceFirst("^https://([^/]+):443$", "https://$1");
    }

    /** Until the token itself expires; 30 days if it can't be read. */
    static Duration lifetime(String refreshToken) {
        try {
            Date exp = SignedJWT.parse(refreshToken).getJWTClaimsSet().getExpirationTime();
            if (exp != null) {
                Duration d = Duration.between(Instant.now(), exp.toInstant());
                return d.isNegative() ? Duration.ZERO : d;
            }
        } catch (Exception ignored) {
            // not a JWT we can read: fall back to the default lifetime
        }
        return Duration.ofDays(30);
    }
}
