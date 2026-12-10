-- Tsundoku hl-67n.105.4.2: Standard Ebooks knows a book by its slug ("author~title~translator" here), which can be
-- far longer than Gutenberg's or Wikisource's numbers. 255 keeps the primary key well inside InnoDB's limit.
ALTER TABLE tsundoku_pd_title MODIFY source_id VARCHAR(255) NOT NULL;
ALTER TABLE tsundoku_pd_download MODIFY source_id VARCHAR(255) NOT NULL;
