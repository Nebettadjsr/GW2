-- NULL means the public item's flags have not been fetched yet (read as tradeable).
-- Existing rows count as incomplete metadata until refetched, so the ordinary metadata repair fills them once.
ALTER TABLE items ADD COLUMN account_bound BOOLEAN;
