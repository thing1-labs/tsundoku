-- Tsundoku hl-67n.44: the integration API for acquisition tools (our add-on, or any other).
-- Acquisition stays out of the core (Jarod, 11-28): tools read the queue and report back here.

-- One row per tool an admin has let in. Only a SHA-256 of the token is kept; the token itself
-- is shown once, when it is made. token_hint is its last four characters, so an admin can tell
-- tokens apart. A revoked row stays, so the history still names the tool.
CREATE TABLE IF NOT EXISTS tsundoku_integration
(
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    name         VARCHAR(100) NOT NULL,
    token_hash   CHAR(64)     NOT NULL,
    token_hint   VARCHAR(8)   NOT NULL,
    created_by   BIGINT       NULL,
    created_at   TIMESTAMP(6) NOT NULL,
    last_used_at TIMESTAMP(6) NULL,
    revoked_at   TIMESTAMP(6) NULL,
    CONSTRAINT uq_tsundoku_integration_token UNIQUE (token_hash)
);

-- The latest report per queued book. Keyed by catalogue id, not by want: one download serves
-- everyone who asked for the book.
CREATE TABLE IF NOT EXISTS tsundoku_acquisition
(
    catalog_id     VARCHAR(64)  NOT NULL PRIMARY KEY,
    state          VARCHAR(16)  NOT NULL,
    progress       TINYINT      NULL,
    message        VARCHAR(500) NULL,
    release_title  VARCHAR(500) NULL,
    integration_id BIGINT       NULL,
    updated_at     TIMESTAMP(6) NOT NULL
);

-- Every report, for the history shown on the want.
CREATE TABLE IF NOT EXISTS tsundoku_acquisition_event
(
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    catalog_id     VARCHAR(64)  NOT NULL,
    integration_id BIGINT       NULL,
    state          VARCHAR(16)  NOT NULL,
    progress       TINYINT      NULL,
    message        VARCHAR(500) NULL,
    release_title  VARCHAR(500) NULL,
    created_at     TIMESTAMP(6) NOT NULL
);
CREATE INDEX idx_tsundoku_acquisition_event_book ON tsundoku_acquisition_event (catalog_id, created_at);
