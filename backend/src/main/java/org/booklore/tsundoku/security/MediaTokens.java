package org.booklore.tsundoku.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.booklore.config.security.JwtUtils;
import org.booklore.model.entity.BookLoreUserEntity;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Tokens for links (hl-67n.14). Covers, book files, fonts and audio are loaded by the browser from
 * plain URLs, so a token has to travel in the URL, where it ends up in server logs, proxy logs and
 * browser history. Upstream put the full API token there; a copy then worked on the whole API for
 * two hours. A media token has its own scope: the media chains accept it, the API refuses it
 * (JwtUtils.validateAccessToken requires the "api" scope), and it is only good for reading.
 */
@Component
@RequiredArgsConstructor
public class MediaTokens {

    static final Set<String> SCOPE = Set.of("media");

    private final JwtUtils jwtUtils;

    /** Lives as long as the access token it is issued with, and is renewed with it. */
    public String issue(BookLoreUserEntity user) {
        return jwtUtils.generateToken(user, 0, JwtUtils.getAccessTokenExpirationMs(), SCOPE);
    }

    public boolean isValid(String token) {
        return token != null && !token.isBlank() && jwtUtils.validateToken(token, SCOPE);
    }

    /** Media tokens only read: no uploads, saves or deletes on the strength of a link. */
    public static boolean isReadOnly(HttpServletRequest request) {
        return "GET".equalsIgnoreCase(request.getMethod()) || "HEAD".equalsIgnoreCase(request.getMethod());
    }

    /** The token from ?token=, or from an Authorization header (the EPUB reader's fetches send it there). */
    public static String from(HttpServletRequest request) {
        String param = request.getParameter("token");
        if (param != null && !param.isBlank()) {
            return param;
        }
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return header.substring(7).trim();
        }
        return null;
    }
}
