-- hl-67n.14: KOReader passwords were stored in plain text next to their MD5. The sync protocol
-- only needs the MD5, so the plain copies go and the column may stay empty.
ALTER TABLE koreader_user MODIFY password VARCHAR(255) NULL;
UPDATE koreader_user SET password = NULL;
