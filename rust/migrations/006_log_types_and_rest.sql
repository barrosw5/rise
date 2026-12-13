-- How each exercise of a routine (and of a workout) is logged: weight, reps and time in any
-- combination. NULL means "the exercise's own kind" (the log_type of the exercise table).
-- These columns have no CHECK, because they also accept the combined kinds (WeightTime...).
ALTER TABLE template_exercise ADD COLUMN log_type TEXT;
ALTER TABLE workout_exercise ADD COLUMN log_type TEXT;

-- A rest for the whole routine. NULL: the rest chosen in the settings of the app.
ALTER TABLE template ADD COLUMN rest_seconds INTEGER;

-- Until now every exercise added to a routine got 90 s of rest written in it, so the rest of
-- the settings was never used. 90 was never chosen by the user: it becomes "not set", and the
-- settings decide again.
UPDATE template_exercise SET rest_seconds = NULL WHERE rest_seconds = 90;
