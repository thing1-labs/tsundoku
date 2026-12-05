package org.booklore.tsundoku.integration;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** A tool an admin has let read the acquisition queue (hl-67n.44). See V6__Integration_api.sql. */
@Entity
@Table(name = "tsundoku_integration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IntegrationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /** SHA-256 of the token, hex. The token itself is never stored. */
    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    /** The token's last four characters, so admins can tell tokens apart. */
    @Column(name = "token_hint", nullable = false, length = 8)
    private String tokenHint;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    public boolean revoked() {
        return revokedAt != null;
    }
}
