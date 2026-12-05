-- Tsundoku hl-67n.60: series matching got better, so the remembered "not found" answers are forgotten
-- and looked up again. Links that were found or chosen by hand are kept.
DELETE FROM tsundoku_catalog_link WHERE kind = 'SERIES' AND catalog_id IS NULL AND chosen_by_user = FALSE;
