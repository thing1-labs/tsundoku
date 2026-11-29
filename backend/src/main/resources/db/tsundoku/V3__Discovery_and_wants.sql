-- Tsundoku F2 + F3: discovery (books you don't own) and the wishlist.

-- Provider responses, already mapped to our own shapes, so pages load without spending
-- Hardcover's daily quota and still show something when the provider is down.
CREATE TABLE IF NOT EXISTS tsundoku_catalog_cache
(
    cache_key  VARCHAR(191) NOT NULL PRIMARY KEY,
    payload    LONGTEXT     NOT NULL,
    fetched_at TIMESTAMP(6) NOT NULL
);

-- Which catalog author or series a local author or series is. local_key is the author id
-- for AUTHOR rows and the normalised series name for SERIES rows. catalog_id NULL records
-- "searched, nothing found", so we don't search again on every page view.
CREATE TABLE IF NOT EXISTS tsundoku_catalog_link
(
    kind           VARCHAR(16)  NOT NULL,
    local_key      VARCHAR(191) NOT NULL,
    catalog_id     VARCHAR(64),
    catalog_name   VARCHAR(255),
    chosen_by_user BOOLEAN      NOT NULL DEFAULT FALSE,
    linked_at      TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (kind, local_key)
);

-- One row per user and wanted book. Status: WANTED (on the list; for non-admins this is
-- also their request), QUEUED (an admin pressed Get; waits for acquisition, F4),
-- DECLINED (an admin said no). "In library" is worked out live, not stored.
CREATE TABLE IF NOT EXISTS tsundoku_want
(
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id         BIGINT       NOT NULL,
    catalog_id      VARCHAR(64)  NOT NULL,
    title           VARCHAR(500) NOT NULL,
    authors         VARCHAR(500),
    series_name     VARCHAR(255),
    series_position FLOAT,
    image_url       VARCHAR(1000),
    release_year    INT,
    formats         VARCHAR(16)  NOT NULL DEFAULT 'ANY',
    status          VARCHAR(16)  NOT NULL DEFAULT 'WANTED',
    origin          VARCHAR(16)  NOT NULL DEFAULT 'MANUAL',
    note            VARCHAR(500),
    created_at      TIMESTAMP(6) NOT NULL,
    decided_by      BIGINT,
    decided_at      TIMESTAMP(6),
    CONSTRAINT uq_tsundoku_want_user_book UNIQUE (user_id, catalog_id),
    CONSTRAINT fk_tsundoku_want_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_tsundoku_want_decided_by FOREIGN KEY (decided_by) REFERENCES users (id) ON DELETE SET NULL
);

CREATE INDEX idx_tsundoku_want_catalog ON tsundoku_want (catalog_id);
CREATE INDEX idx_tsundoku_want_status ON tsundoku_want (status);
