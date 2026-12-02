-- The target of each exercise in a routine: reps for normal exercises, seconds for timed ones
-- (stretches, planks). NULL means "not set": the app then suggests 10 reps or 30 seconds.
ALTER TABLE template_exercise ADD COLUMN target_value INTEGER;

-- Set user version to 3
PRAGMA user_version = 3;
