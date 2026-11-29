-- Tsundoku T1: a book file may live in a different folder of the library than its book.
-- NULL (the normal case) means "the book's folder". See BookFileEntity#libraryPath.
-- Idempotent on purpose, in case upstream ever adds the same column.

ALTER TABLE book_file
    ADD COLUMN IF NOT EXISTS library_path_id BIGINT NULL;

ALTER TABLE book_file
    ADD CONSTRAINT fk_book_file_library_path FOREIGN KEY IF NOT EXISTS (library_path_id)
        REFERENCES library_path (id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS idx_book_file_library_path ON book_file (library_path_id);
