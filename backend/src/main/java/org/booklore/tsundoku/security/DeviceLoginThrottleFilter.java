package org.booklore.tsundoku.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.function.Function;

/**
 * Applies {@link CredentialThrottle} to one device login (hl-67n.14). Sits early in that login's
 * security chain: refuses with 429 while the address or user name is blocked, otherwise lets the
 * request through and afterwards counts it as a failure when credentials were sent but nobody was
 * signed in. Not a Spring bean, so the servlet container does not also run it on every request.
 */
public class DeviceLoginThrottleFilter extends OncePerRequestFilter {

    private final CredentialThrottle throttle;
    private final String kind;
    private final Function<HttpServletRequest, String> username;

    public DeviceLoginThrottleFilter(CredentialThrottle throttle, String kind, Function<HttpServletRequest, String> username) {
        this.throttle = throttle;
        this.kind = kind;
        this.username = username;
    }

    /** OPDS and the Komga API: HTTP Basic. */
    public static DeviceLoginThrottleFilter basic(CredentialThrottle throttle, String kind) {
        return new DeviceLoginThrottleFilter(throttle, kind, DeviceLoginThrottleFilter::basicUsername);
    }

    /** KOReader sync: the user name is in a header, the MD5 key in another. */
    public static DeviceLoginThrottleFilter koreader(CredentialThrottle throttle) {
        return new DeviceLoginThrottleFilter(throttle, "koreader",
                r -> r.getHeader("x-auth-key") == null ? null : r.getHeader("x-auth-user"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String name = username.apply(request);
        if (name == null) {
            chain.doFilter(request, response); // no credentials sent: nothing to count
            return;
        }
        String ip = request.getRemoteAddr();
        if (throttle.isBlocked(kind, ip, name)) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(CredentialThrottle.WINDOW.toSeconds()));
            response.setContentType("application/json");
            response.getWriter().write("{\"message\":\"Too many failed login attempts. Please try again later.\"}");
            return;
        }
        chain.doFilter(request, response);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throttle.failed(kind, ip, name);
        } else {
            throttle.succeeded(kind, ip, name);
        }
    }

    static String basicUsername(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Basic ", 0, 6)) {
            return null;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            return colon < 0 ? decoded : decoded.substring(0, colon);
        } catch (IllegalArgumentException e) {
            return ""; // malformed credentials still count against the address
        }
    }
}
