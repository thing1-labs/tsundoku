-- Tsundoku hl-67n.104: pairs of library authors the user said are two different people, so
-- "Combine duplicate authors" stops suggesting them. Low id first; gone with either author.
CREATE TABLE IF NOT EXISTS tsundoku_author_dismissal
(
    author_low_id  BIGINT       NOT NULL,
    author_high_id BIGINT       NOT NULL,
    created_at     TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (author_low_id, author_high_id),
    CONSTRAINT fk_tsundoku_author_dismissal_low FOREIGN KEY (author_low_id) REFERENCES author (id) ON DELETE CASCADE,
    CONSTRAINT fk_tsundoku_author_dismissal_high FOREIGN KEY (author_high_id) REFERENCES author (id) ON DELETE CASCADE
);
