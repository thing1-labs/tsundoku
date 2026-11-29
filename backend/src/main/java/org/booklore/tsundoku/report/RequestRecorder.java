package org.booklore.tsundoku.report;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.booklore.model.dto.BookLoreUser;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Instant;
import java.util.List;

/**
 * Notes each signed-in user's API requests for their problem reports (hl-67n.41). Runs inside the
 * security chain, where the user is still known; the path is kept without its query string, which
 * can carry a token.
 */
@Configuration
@RequiredArgsConstructor
public class RequestRecorder implements WebMvcConfigurer, HandlerInterceptor {

    static final String REPORT_PATH = "/api/v1/tsundoku/report";
    private static final String STARTED = RequestRecorder.class.getName() + ".started";

    private final RecentRequests recent;

    @Override
    public void addInterceptors(@NonNull InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull Object handler) {
        request.setAttribute(STARTED, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull Object handler, Exception ex) {
        String path = request.getRequestURI();
        Object id = request.getAttribute(RequestIds.MDC_KEY);
        Long user = userId();
        if (user == null || id == null || path == null || path.startsWith(REPORT_PATH)) {
            return;
        }
        Object started = request.getAttribute(STARTED);
        long millis = started instanceof Long s ? (System.nanoTime() - s) / 1_000_000 : -1;
        int status = ex != null && response.getStatus() < 400 ? 500 : response.getStatus();
        recent.record(user, new RecentRequests.Entry(id.toString(), Instant.now(), request.getMethod(), Redact.text(path), status, millis, List.of()));
    }

    private static Long userId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof BookLoreUser u && u.getId() != null && u.getId() > 0) {
            return u.getId();
        }
        return null;
    }
}
