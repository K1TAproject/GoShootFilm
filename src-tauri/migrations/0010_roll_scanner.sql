ALTER TABLE rolls ADD COLUMN scanner TEXT DEFAULT NULL;

-- Scanner edits are part of a roll's metadata, so they must advance the same
-- mobile-sync revision as the existing roll fields.
DROP TRIGGER IF EXISTS trg_sync_roll_update;

CREATE TRIGGER trg_sync_roll_update
AFTER UPDATE OF camera_id, film_stock_id, roll_index, shot_month, city, scanner, note ON rolls
WHEN OLD.camera_id IS NOT NEW.camera_id
  OR OLD.film_stock_id IS NOT NEW.film_stock_id
  OR OLD.roll_index IS NOT NEW.roll_index
  OR OLD.shot_month IS NOT NEW.shot_month
  OR OLD.city IS NOT NEW.city
  OR OLD.scanner IS NOT NEW.scanner
  OR OLD.note IS NOT NEW.note
BEGIN
    UPDATE sync_entities
    SET revision = revision + 1,
        updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now'),
        deleted = 0
    WHERE entity_type = 'roll' AND local_id = NEW.id;
    INSERT INTO sync_changes (entity_type, sync_id, revision, deleted, changed_at)
    SELECT 'roll', sync_id, revision, 0, updated_at
    FROM sync_entities WHERE entity_type = 'roll' AND local_id = NEW.id;
END;
