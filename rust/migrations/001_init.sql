-- 1. User Profile (single row, id = 1)
CREATE TABLE IF NOT EXISTS user_profile (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    sex TEXT CHECK (sex IN ('Male', 'Female')),
    birth_year INTEGER,
    height_cm INTEGER,
    dumbbell_weight_mode TEXT NOT NULL DEFAULT 'PerDumbbell' CHECK (dumbbell_weight_mode IN ('PerDumbbell', 'Total')),
    updated_at INTEGER NOT NULL
);

-- 2. Body Weight History
CREATE TABLE IF NOT EXISTS body_weight_entry (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    weight_grams INTEGER NOT NULL,
    measured_at INTEGER NOT NULL
);

-- 3. Exercises (catalogue + custom)
CREATE TABLE IF NOT EXISTS exercise (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    category TEXT NOT NULL,
    equipment TEXT,
    force TEXT,
    level TEXT NOT NULL,
    mechanic TEXT,
    primary_muscles TEXT NOT NULL,   -- JSON array e.g. ["chest", "triceps"]
    secondary_muscles TEXT NOT NULL, -- JSON array
    instructions TEXT NOT NULL,      -- JSON array of steps
    images TEXT NOT NULL,            -- JSON array of image paths
    log_type TEXT NOT NULL CHECK (log_type IN ('WeightReps', 'RepsOnly', 'Time')),
    is_custom INTEGER NOT NULL DEFAULT 0
);

-- 4. Templates
CREATE TABLE IF NOT EXISTS template (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    notes TEXT,
    created_at INTEGER NOT NULL
);

-- 5. Template Exercises
CREATE TABLE IF NOT EXISTS template_exercise (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    template_id INTEGER NOT NULL REFERENCES template(id) ON DELETE CASCADE,
    exercise_id TEXT NOT NULL REFERENCES exercise(id),
    position INTEGER NOT NULL,
    target_sets INTEGER,
    rest_seconds INTEGER
);

-- 6. Workout Sessions
CREATE TABLE IF NOT EXISTS workout (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    template_id INTEGER REFERENCES template(id) ON DELETE SET NULL,
    name TEXT NOT NULL,
    started_at INTEGER NOT NULL,
    finished_at INTEGER,
    notes TEXT
);

-- 7. Exercises inside a Workout
CREATE TABLE IF NOT EXISTS workout_exercise (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    workout_id INTEGER NOT NULL REFERENCES workout(id) ON DELETE CASCADE,
    exercise_id TEXT NOT NULL REFERENCES exercise(id),
    position INTEGER NOT NULL,
    notes TEXT
);

-- 8. Sets Logged in Real-Time
CREATE TABLE IF NOT EXISTS set_entry (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    workout_exercise_id INTEGER NOT NULL REFERENCES workout_exercise(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    set_type TEXT NOT NULL CHECK (set_type IN ('WarmUp', 'Normal')),
    weight_grams INTEGER,
    reps INTEGER,
    duration_seconds INTEGER,
    logged_at INTEGER NOT NULL
);

-- Set user version to 1
PRAGMA user_version = 1;