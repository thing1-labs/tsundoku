package org.booklore.tsundoku.gallery;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** An integration an admin added from the gallery (hl-67n.105). */
@Entity
@Table(name = "tsundoku_installed_integration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InstalledIntegrationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "manifest_id", nullable = false, length = 64)
    private String manifestId;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "version", nullable = false, length = 32)
    private String version;

    @Column(name = "kind", nullable = false, length = 16)
    private String kind;

    @Column(name = "official", nullable = false)
    private boolean official;

    @Column(name = "manifest_json", nullable = false, columnDefinition = "MEDIUMTEXT")
    private String manifestJson;

    @Column(name = "manifest_sha256", nullable = false, length = 64)
    private String manifestSha256;

    /** Non-secret values plus the source switches, as JSON. */
    @Column(name = "settings_json", nullable = false, columnDefinition = "TEXT")
    private String settingsJson;

    /** The secret values, as one JSON map sealed by {@link SecretBox}; null when none is set. */
    @Column(name = "secrets_blob", columnDefinition = "TEXT")
    private String secretsBlob;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /** A service integration's token (tsundoku_integration.id); null for sources. */
    @Column(name = "integration_id")
    private Long integrationId;

    @Column(name = "installed_by")
    private Long installedBy;

    @Column(name = "installed_at", nullable = false)
    private Instant installedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
