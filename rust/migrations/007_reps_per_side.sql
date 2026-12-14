-- Reps counted for each side (left and right) instead of together. Chosen per exercise of a
-- routine, like log_type, and copied to the workout. 0: the reps are counted together.
ALTER TABLE template_exercise ADD COLUMN per_side INTEGER NOT NULL DEFAULT 0;
ALTER TABLE workout_exercise ADD COLUMN per_side INTEGER NOT NULL DEFAULT 0;

-- The reps of the right side. NULL: a set counted together (the usual case). When it is set,
-- `reps` holds the reps of the left side.
ALTER TABLE set_entry ADD COLUMN reps_right INTEGER;
