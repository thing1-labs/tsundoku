-- Tsundoku hl-67n.22: what the Review Matches page lists besides books with no match.

-- The latest result a metadata fetch dropped because it did not look like our book; removed when a
-- later fetch accepts a result from the same provider.
CREATE TABLE IF NOT EXISTS tsundoku_match_rejection
(
    book_id     BIGINT       NOT NULL,
    provider    VARCHAR(32)  NOT NULL,
    their_title VARCHAR(512),
    reason      VARCHAR(255) NOT NULL,
    rejected_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (book_id, provider)
);

-- Books whose stored, unlocked Hardcover id names a different title; replaced by each check.
CREATE TABLE IF NOT EXISTS tsundoku_match_suspect
(
    book_id           BIGINT       NOT NULL PRIMARY KEY,
    hardcover_book_id VARCHAR(100) NOT NULL,
    their_title       VARCHAR(512),
    checked_at        TIMESTAMP(6) NOT NULL
);
