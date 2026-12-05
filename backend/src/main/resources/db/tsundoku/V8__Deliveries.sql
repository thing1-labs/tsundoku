-- Tsundoku hl-67n.61: which catalogue book a file in BookDrop is, as told by the tool that put it there.
CREATE TABLE IF NOT EXISTS tsundoku_delivery
(
    file_name    VARCHAR(512) NOT NULL PRIMARY KEY,
    catalog_id   VARCHAR(64)  NOT NULL,
    delivered_at TIMESTAMP(6) NOT NULL
);
