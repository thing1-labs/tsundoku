-- hl-67n.13.2 (Jarod 12-10): a want whose book is in the library leaves the list for the history.
-- Schema only; the sweep (WantArrivals) moves wants to ARRIVED and sets this.
ALTER TABLE tsundoku_want ADD COLUMN IF NOT EXISTS arrived_at TIMESTAMP(6) NULL;
