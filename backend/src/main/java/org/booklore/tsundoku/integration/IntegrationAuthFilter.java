package org.booklore.tsundoku.integration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.booklore.tsundoku.security.CredentialThrottle;
import org.springframework.boot.web.servlet.FilterRegistration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Lets a tool in with its integration token (hl-67n.44): {@code Authorization: Bearer tsk_...} or
 * {@code X-Api-Key: tsk_...}. Only on the integration API's own security chain, so a token opens
 * nothing else, and a user's login does not open the integration API. Wrong tokens count against
 * the caller's address like a wrong device password (CredentialThrottle).
 */
@Component
@FilterRegistration(enabled = false) // only in its security chain, not as a servlet filter for every request
@RequiredArgsConstructor
public class IntegrationAuthFilter extends OncePerRequestFilter {

    static final String THROTTLE_KIND = "integration";

    private final IntegrationService integrations;
    private final CredentialThrottle throttle;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String ip = request.getRemoteAddr();
        if (throttle.isBlocked(THROTTLE_KIND, ip, null)) {
            response.sendError(429, "Too many failed attempts; try again later");
            return;
        }
        String token = token(request);
        Optional<IntegrationPrincipal> caller = token == null ? Optional.empty() : integrations.authenticate(token);
        if (caller.isEmpty()) {
            // only a well-formed token is a guess worth counting; anything else (a user's JWT, say)
            // is refused without a database lookup anyway
            if (IntegrationTokens.looksValid(token)) {
                throttle.failed(THROTTLE_KIND, ip, null);
            }
            response.setHeader("WWW-Authenticate", "Bearer realm=\"tsundoku-integration\"");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "A valid integration token is required");
            return;
        }
        throttle.succeeded(THROTTLE_KIND, ip, null);
        var auth = new UsernamePasswordAuthenticationToken(caller.get(), null,
                List.of(new SimpleGrantedAuthority(IntegrationPrincipal.ROLE)));
        SecurityContextHolder.getContext().setAuthentication(auth);
        chain.doFilter(request, response);
    }

    static String token(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return header.substring(7).trim();
        }
        String key = request.getHeader("X-Api-Key");
        return key == null || key.isBlank() ? null : key.trim();
    }
}
