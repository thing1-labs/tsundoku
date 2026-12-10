-- Tsundoku hl-67n.105.4: public domain ebooks. Users browse the sources' catalogues and add one book at a time;
-- nothing is downloaded in bulk (Jarod, 12-08). Only catalogue data is stored here; a book's file is fetched
-- when someone adds it, into the library the admin chose on the integration's panel.

-- What the sources offer, as of each source's last catalogue fetch (Project Gutenberg: weekly).
CREATE TABLE IF NOT EXISTS tsundoku_pd_title
(
    source    VARCHAR(16)   NOT NULL,
    source_id VARCHAR(32)   NOT NULL,
    title     VARCHAR(1000) NOT NULL,
    authors   VARCHAR(1000) NOT NULL,
    language  VARCHAR(32)   NOT NULL,
    subjects  VARCHAR(2000) NOT NULL,
    issued    DATE          NULL,
    PRIMARY KEY (source, source_id),
    INDEX idx_tsundoku_pd_title_title (title(100))
);

-- One row per source: when its catalogue was last fetched, and the last error if the fetch failed.
CREATE TABLE IF NOT EXISTS tsundoku_pd_catalog
(
    source     VARCHAR(16)  NOT NULL PRIMARY KEY,
    fetched_at TIMESTAMP(6) NULL,
    titles     INT          NOT NULL DEFAULT 0,
    last_error VARCHAR(500) NULL,
    tried_at   TIMESTAMP(6) NULL
);

-- Books users added: queued, fetched one at a time per Tsundoku, then imported into the library.
CREATE TABLE IF NOT EXISTS tsundoku_pd_download
(
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    source       VARCHAR(16)   NOT NULL,
    source_id    VARCHAR(32)   NOT NULL,
    title        VARCHAR(1000) NOT NULL,
    authors      VARCHAR(1000) NOT NULL,
    library_id   BIGINT        NOT NULL,
    requested_by BIGINT        NOT NULL,
    state        VARCHAR(16)   NOT NULL,
    message      VARCHAR(500)  NULL,
    file_path    VARCHAR(1000) NULL,
    created_at   TIMESTAMP(6)  NOT NULL,
    updated_at   TIMESTAMP(6)  NOT NULL,
    INDEX idx_tsundoku_pd_download_book (source, source_id),
    INDEX idx_tsundoku_pd_download_created (created_at)
);
