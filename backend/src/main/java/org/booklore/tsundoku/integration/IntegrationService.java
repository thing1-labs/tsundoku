package org.booklore.tsundoku.integration;

import lombok.RequiredArgsConstructor;
import org.booklore.model.enums.AuditAction;
import org.booklore.service.audit.AuditService;
import lombok.extern.slf4j.Slf4j;
import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.ApiError;
import org.booklore.tsundoku.gallery.InstalledIntegrationRepository;
import org.booklore.tsundoku.integration.IntegrationDtos.CreatedIntegration;
import org.booklore.tsundoku.integration.IntegrationDtos.IntegrationView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Integration tokens: made and revoked by admins, checked on every tool request (hl-67n.44). */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationService {

    /** last_used_at is for the admin page, not an audit log: one write per few minutes is enough. */
    static final Duration LAST_USED_RESOLUTION = Duration.ofMinutes(5);

    private final IntegrationRepository integrations;
    private final InstalledIntegrationRepository installed;
    private final AuthenticationService authenticationService;
    private final AuditService audit;
    private final Clock clock = Clock.systemUTC();

    @Transactional(readOnly = true)
    public List<IntegrationView> list() {
        // A gallery integration's token is replaced or revoked on its gallery row; listed here too, a Revoke cut the
        // service off while its row still read installed (hl-67n.117).
        Set<Long> linked = installed.linkedIntegrationIds();
        return integrations.findAllByOrderByCreatedAtDesc().stream().filter(e -> !linked.contains(e.getId()))
                .map(IntegrationService::view).toList();
    }

    @Transactional
    public CreatedIntegration create(String name) {
        String token = IntegrationTokens.newToken();
        IntegrationEntity e = integrations.save(IntegrationEntity.builder()
                .name(name.trim())
                .tokenHash(IntegrationTokens.hash(token))
                .tokenHint(IntegrationTokens.hint(token))
                .createdBy(authenticationService.getAuthenticatedUser().getId())
                .createdAt(clock.instant())
                .build());
        log.info("Integration '{}' (id {}) created", e.getName(), e.getId());
        // The token hint only, never the token (hl-67n.103.14).
        audit.log(AuditAction.INTEGRATION_TOKEN_CREATED, "Integration", e.getId(),
                "Integration token created: " + e.getName() + " (" + e.getTokenHint() + ")");
        return new CreatedIntegration(view(e), token);
    }

    /** Revoke from Manual tokens: refused for a gallery integration's token, which its row manages (hl-67n.117). */
    @Transactional
    public void revokeManual(long id) {
        installed.findByIntegrationId(id).ifPresent(row -> {
            throw ApiError.CONFLICT.createException("This token belongs to " + row.getName()
                    + " from the gallery. Use New token or Remove on its row under Integrations gallery.");
        });
        revoke(id);
    }

    /** Revokes any token: the gallery uses it when a row's token is replaced or the row removed. */
    @Transactional
    public void revoke(long id) {
        IntegrationEntity e = integrations.findById(id)
                .orElseThrow(() -> ApiError.GENERIC_NOT_FOUND.createException("No such integration"));
        if (!e.revoked()) {
            e.setRevokedAt(clock.instant());
            log.info("Integration '{}' (id {}) revoked", e.getName(), e.getId());
            audit.log(AuditAction.INTEGRATION_TOKEN_REVOKED, "Integration", e.getId(), "Integration token revoked: " + e.getName());
        }
    }

    /** The tool this token belongs to, if the token is current. */
    @Transactional
    public Optional<IntegrationPrincipal> authenticate(String token) {
        if (!IntegrationTokens.looksValid(token)) {
            return Optional.empty();
        }
        Optional<IntegrationEntity> found = integrations.findByTokenHash(IntegrationTokens.hash(token)).filter(e -> !e.revoked());
        found.ifPresent(e -> {
            Instant now = clock.instant();
            if (e.getLastUsedAt() == null || e.getLastUsedAt().plus(LAST_USED_RESOLUTION).isBefore(now)) {
                e.setLastUsedAt(now);
            }
        });
        return found.map(e -> new IntegrationPrincipal(e.getId(), e.getName()));
    }

    static IntegrationView view(IntegrationEntity e) {
        return new IntegrationView(e.getId(), e.getName(), e.getTokenHint(), e.getCreatedAt(), e.getLastUsedAt(), e.getRevokedAt());
    }
}
