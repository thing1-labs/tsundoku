-- Tsundoku hl-67n.66: one status per book and format, so an ebook's report does not hide the audiobook's.
-- '' is a report that named no format (an older tool, or one that only does one kind).
ALTER TABLE tsundoku_acquisition
    ADD COLUMN IF NOT EXISTS format VARCHAR(16) NOT NULL DEFAULT '' AFTER catalog_id,
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (catalog_id, format);

ALTER TABLE tsundoku_acquisition_event
    ADD COLUMN IF NOT EXISTS format VARCHAR(16) NOT NULL DEFAULT '' AFTER catalog_id;

-- hl-67n.63: which tool delivered a file, for admins.
ALTER TABLE tsundoku_delivery
    ADD COLUMN IF NOT EXISTS integration_id BIGINT NULL;
