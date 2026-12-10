-- Tsundoku hl-67n.105: the integrations gallery. Admins add integrations from the official list or
-- from a file; each one's settings live here and are edited on Settings -> Integrations.

-- One row per added integration. manifest_json is the manifest as added (checked again on every
-- read), so an update shows exactly what changed. Secrets are kept apart, encrypted with the key in
-- the data folder (SecretBox); settings_json never holds one.
CREATE TABLE IF NOT EXISTS tsundoku_installed_integration
(
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    manifest_id     VARCHAR(64)  NOT NULL,
    name            VARCHAR(100) NOT NULL,
    version         VARCHAR(32)  NOT NULL,
    kind            VARCHAR(16)  NOT NULL,
    official        BOOLEAN      NOT NULL,
    manifest_json   MEDIUMTEXT   NOT NULL,
    manifest_sha256 CHAR(64)     NOT NULL,
    settings_json   TEXT         NOT NULL,
    secrets_blob    TEXT         NULL,
    enabled         BOOLEAN      NOT NULL,
    integration_id  BIGINT       NULL,
    installed_by    BIGINT       NULL,
    installed_at    TIMESTAMP(6) NOT NULL,
    updated_at      TIMESTAMP(6) NOT NULL,
    CONSTRAINT uq_tsundoku_installed_integration UNIQUE (manifest_id)
);

-- The official list as last fetched by an admin's Refresh (one row). Until then, and when the fetch
-- fails, the list shipped inside Tsundoku is used.
CREATE TABLE IF NOT EXISTS tsundoku_gallery_index
(
    id         TINYINT      NOT NULL PRIMARY KEY,
    index_json MEDIUMTEXT   NOT NULL,
    source_url VARCHAR(500) NOT NULL,
    fetched_at TIMESTAMP(6) NOT NULL
);
