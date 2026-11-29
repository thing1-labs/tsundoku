-- Tsundoku F5: pairs of books the user said are NOT editions of the same work,
-- so the "Combine editions" page stops suggesting them. Stored low id first.
CREATE TABLE IF NOT EXISTS tsundoku_edition_dismissal
(
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    book_low_id  BIGINT    NOT NULL,
    book_high_id BIGINT    NOT NULL,
    created_at   TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_tsundoku_edition_dismissal UNIQUE (book_low_id, book_high_id),
    CONSTRAINT fk_tsundoku_edition_dismissal_low FOREIGN KEY (book_low_id) REFERENCES book (id) ON DELETE CASCADE,
    CONSTRAINT fk_tsundoku_edition_dismissal_high FOREIGN KEY (book_high_id) REFERENCES book (id) ON DELETE CASCADE
);
