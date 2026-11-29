-- Tsundoku: small named values the fork keeps between runs (e.g. which authors the automatic
-- author-info fetch has already seen).
CREATE TABLE IF NOT EXISTS tsundoku_state
(
    name       VARCHAR(100) NOT NULL PRIMARY KEY,
    value      VARCHAR(255),
    updated_at TIMESTAMP(6) NOT NULL
);
