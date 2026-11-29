package org.booklore.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.booklore.tsundoku.security.RefreshCookie;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import org.booklore.config.security.service.LogoutService;
import org.booklore.model.dto.request.LogoutRequest;
import org.booklore.model.dto.response.LogoutResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@AllArgsConstructor
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Endpoints for user authentication, registration, and token management")
public class LogoutController {

    private final LogoutService logoutService;
    // TSUNDOKU: allowed origins for the refresh cookie (hl-67n.14)
    private final Environment environment;

    @Operation(
            summary = "Logout user",
            description = "Logout the current user and invalidate refresh token state when provided.",
            operationId = "logout"
    )
    @PostMapping("/logout")
    public ResponseEntity<LogoutResponse> logout(Authentication auth,
                                                  @RequestBody(required = false) LogoutRequest request,
                                                  @RequestHeader(value = "Origin", required = false) String origin,
                                                  HttpServletRequest httpRequest) {
        // TSUNDOKU: the web app's refresh token is the HttpOnly cookie; revoke it and clear the cookie (hl-67n.14)
        String bodyToken = request != null ? request.refreshToken() : null;
        String refreshToken = bodyToken != null && !bodyToken.isBlank() ? bodyToken
                : (RefreshCookie.isTrustedOrigin(httpRequest, environment.getProperty("app.cors.allowed-origins")) ? RefreshCookie.read(httpRequest) : null);
        LogoutResponse response = logoutService.logout(auth, refreshToken, origin);
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, RefreshCookie.clear(httpRequest)).body(response);
    }
}
