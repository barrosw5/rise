-- Per-exercise settings for the double progression: the rep range and the weight step.
-- A row only exists when the user changed the defaults (8-12 reps, step from the settings).
-- Written with IF NOT EXISTS because it runs every time the database opens: the version
-- number 4 is already used by the starter routines, so it cannot also track this change.
CREATE TABLE IF NOT EXISTS exercise_progression (
    exercise_id TEXT PRIMARY KEY REFERENCES exercise(id) ON DELETE CASCADE,
    rep_min INTEGER NOT NULL CHECK (rep_min > 0),
    rep_max INTEGER NOT NULL CHECK (rep_max >= rep_min),
    step_grams INTEGER NOT NULL CHECK (step_grams > 0)
);
