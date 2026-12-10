-- Tsundoku hl-67n.108: genres that only name a format ("Audiobook", "Ebooks", "epub; ebook") came in with
-- book metadata and made the genre filter list books with no audio copy. New metadata drops them
-- (FormatGenres); this removes them from existing books. Same word list as FormatGenres.FORMAT_WORDS:
-- a name matches when every part, split on ; , / |, is one of those words. Books whose genres the
-- user locked keep theirs. Approved by Jarod 12-09.
DELETE m FROM book_metadata_category_mapping m
JOIN category c ON c.id = m.category_id
JOIN book_metadata bm ON bm.book_id = m.book_id
WHERE COALESCE(bm.categories_locked, FALSE) = FALSE
  AND LOWER(TRIM(c.name)) REGEXP '^(audiobooks?|audio books?|audio|audible|audible audio|audio cd|mp3|m4b|unabridged|abridged|e-?books?|electronic books?|kindle|kindle edition|kindle ebooks?|epub|mobi|azw3|pdf)[.]*([[:space:]]*[;,/|][[:space:]]*(audiobooks?|audio books?|audio|audible|audible audio|audio cd|mp3|m4b|unabridged|abridged|e-?books?|electronic books?|kindle|kindle edition|kindle ebooks?|epub|mobi|azw3|pdf)[.]*)*$';

DELETE c FROM category c
LEFT JOIN book_metadata_category_mapping m ON m.category_id = c.id
WHERE m.category_id IS NULL
  AND LOWER(TRIM(c.name)) REGEXP '^(audiobooks?|audio books?|audio|audible|audible audio|audio cd|mp3|m4b|unabridged|abridged|e-?books?|electronic books?|kindle|kindle edition|kindle ebooks?|epub|mobi|azw3|pdf)[.]*([[:space:]]*[;,/|][[:space:]]*(audiobooks?|audio books?|audio|audible|audible audio|audio cd|mp3|m4b|unabridged|abridged|e-?books?|electronic books?|kindle|kindle edition|kindle ebooks?|epub|mobi|azw3|pdf)[.]*)*$';
