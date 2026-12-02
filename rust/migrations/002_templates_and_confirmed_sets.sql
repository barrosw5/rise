-- Favourite routines show up as shortcuts on the Home screen
ALTER TABLE template ADD COLUMN is_favorite INTEGER NOT NULL DEFAULT 0;

-- A set copied from an old workout is only a suggestion until the user confirms it.
-- Existing sets (and new ones logged by hand) are already confirmed.
ALTER TABLE set_entry ADD COLUMN confirmed INTEGER NOT NULL DEFAULT 1;

-- Set user version to 2
PRAGMA user_version = 2;
