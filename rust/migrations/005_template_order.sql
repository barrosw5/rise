-- The order of the routines is chosen by the user (drag and drop on the Workouts screen).
-- Smaller numbers come first. Favourites are still shown above the others; this number
-- orders the routines inside each of the two groups.
ALTER TABLE template ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0;

-- Existing routines keep the order they had: alphabetical (ignoring case), ties by id
UPDATE template SET sort_order = (
    SELECT COUNT(*) FROM template t2
    WHERE t2.name COLLATE NOCASE < template.name COLLATE NOCASE
       OR (t2.name COLLATE NOCASE = template.name COLLATE NOCASE AND t2.id < template.id)
);

-- A new routine goes to the end, wherever it is created (the editor, a shared file, a
-- backup, the example routines), so no INSERT has to know about the column
CREATE TRIGGER IF NOT EXISTS template_sort_order_on_insert
AFTER INSERT ON template
BEGIN
    UPDATE template
    SET sort_order = (SELECT COALESCE(MAX(sort_order), 0) + 1 FROM template WHERE id <> NEW.id)
    WHERE id = NEW.id;
END;
