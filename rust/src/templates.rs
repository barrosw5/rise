use crate::db::{
    RiseStore, StoreError, get_active_workout, get_workout_exercise_log_type, parse_log_type,
    row_to_set_entry,
};
use crate::model::{SetEntry, Template, TemplateExercise};
use crate::rules::{LogType, log_type_parts};
use rusqlite::{OptionalExtension, params};

fn row_to_template(row: &rusqlite::Row) -> Result<Template, rusqlite::Error> {
    Ok(Template {
        id: row.get("id")?,
        name: row.get("name")?,
        notes: row.get("notes")?,
        created_at: row.get("created_at")?,
        is_favorite: row.get("is_favorite")?,
        rest_seconds: row.get("rest_seconds")?,
    })
}

// True when the target of this kind is a time in seconds (it has no reps to count)
fn target_is_seconds(log_type: LogType) -> bool {
    let parts = log_type_parts(log_type);
    parts.time && !parts.reps
}

// The first target of a new exercise: 10 reps, or 30 seconds when only the time counts
fn default_target(log_type: LogType) -> u32 {
    if target_is_seconds(log_type) { 30 } else { 10 }
}

fn row_to_template_exercise(row: &rusqlite::Row) -> Result<TemplateExercise, rusqlite::Error> {
    let log_type_text: String = row.get("log_type")?;
    Ok(TemplateExercise {
        log_type: parse_log_type(&log_type_text)?,
        id: row.get("id")?,
        template_id: row.get("template_id")?,
        exercise_id: row.get("exercise_id")?,
        position: row.get("position")?,
        target_sets: row.get("target_sets")?,
        target_value: row.get("target_value")?,
        rest_seconds: row.get("rest_seconds")?,
        per_side: row.get("per_side")?,
    })
}

// Checks that `ids` is exactly the list of rows of one parent (every id once, none missing,
// none from another parent). `existing` are the ids the parent really has.
fn check_full_order(ids: &[i64], existing: &[i64], what: &str) -> Result<(), StoreError> {
    let mut given = ids.to_vec();
    given.sort_unstable();
    let mut real = existing.to_vec();
    real.sort_unstable();
    if given != real {
        return Err(validation(&format!(
            "the new order must have every {what} once"
        )));
    }
    Ok(())
}

fn validation(message: &str) -> StoreError {
    StoreError::Validation(message.to_string())
}

// Routines (templates), starting workouts from them, and "what did I do last time"
#[uniffi::export]
impl RiseStore {
    pub fn create_template(
        &self,
        name: String,
        notes: Option<String>,
        created_at: i64,
    ) -> Result<i64, StoreError> {
        if name.trim().is_empty() {
            return Err(validation("template name cannot be empty"));
        }
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO template (name, notes, created_at) VALUES (?1, ?2, ?3);",
            params![name.trim(), notes, created_at],
        )?;
        Ok(conn.last_insert_rowid())
    }

    pub fn update_template(
        &self,
        template_id: i64,
        name: String,
        notes: Option<String>,
    ) -> Result<(), StoreError> {
        if name.trim().is_empty() {
            return Err(validation("template name cannot be empty"));
        }
        let conn = self.lock()?;
        let changed = conn.execute(
            "UPDATE template SET name = ?1, notes = ?2 WHERE id = ?3;",
            params![name.trim(), notes, template_id],
        )?;
        if changed == 0 {
            return Err(validation("template not found"));
        }
        Ok(())
    }

    // Saves the order of the routines as the user arranged them: `ids` is the list in the
    // order it is shown. Favourites still come first, so only the order inside each group
    // matters. Nothing is saved if an id is unknown or repeated.
    pub fn reorder_templates(&self, ids: Vec<i64>) -> Result<(), StoreError> {
        let mut unique = ids.clone();
        unique.sort_unstable();
        unique.dedup();
        if unique.len() != ids.len() {
            return Err(validation("template not found"));
        }

        let mut conn = self.lock()?;
        // All the numbers change together, or none does
        let tx = conn.transaction()?;
        for (index, id) in ids.iter().enumerate() {
            let changed = tx.execute(
                "UPDATE template SET sort_order = ?1 WHERE id = ?2;",
                params![index as i64 + 1, id],
            )?;
            if changed == 0 {
                // Dropping `tx` without commit undoes the updates already made
                return Err(validation("template not found"));
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn set_template_favorite(
        &self,
        template_id: i64,
        favorite: bool,
    ) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let changed = conn.execute(
            "UPDATE template SET is_favorite = ?1 WHERE id = ?2;",
            params![favorite, template_id],
        )?;
        if changed == 0 {
            return Err(validation("template not found"));
        }
        Ok(())
    }

    // Deleting a template also deletes its exercises (ON DELETE CASCADE).
    // Workouts already done from it are kept (their template_id becomes NULL).
    pub fn delete_template(&self, template_id: i64) -> Result<(), StoreError> {
        let conn = self.lock()?;
        conn.execute("DELETE FROM template WHERE id = ?1;", [template_id])?;
        Ok(())
    }

    // Favourites first, then in the order the user arranged them (see `reorder_templates`)
    pub fn list_templates(&self) -> Result<Vec<Template>, StoreError> {
        let conn = self.lock()?;
        let mut stmt = conn.prepare(
            "SELECT id, name, notes, created_at, is_favorite, rest_seconds FROM template
             ORDER BY is_favorite DESC, sort_order ASC, id ASC;",
        )?;
        let templates = stmt
            .query_map([], row_to_template)?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(templates)
    }

    pub fn get_template(&self, template_id: i64) -> Result<Option<Template>, StoreError> {
        let conn = self.lock()?;
        Ok(conn
            .query_row(
                "SELECT id, name, notes, created_at, is_favorite, rest_seconds
                 FROM template WHERE id = ?1;",
                [template_id],
                row_to_template,
            )
            .optional()?)
    }

    pub fn list_template_exercises(
        &self,
        template_id: i64,
    ) -> Result<Vec<TemplateExercise>, StoreError> {
        let conn = self.lock()?;
        let mut stmt = conn.prepare(
            "SELECT te.id, te.template_id, te.exercise_id, te.position, te.target_sets,
                    te.target_value, te.rest_seconds, te.per_side,
                    COALESCE(te.log_type, e.log_type) AS log_type
             FROM template_exercise te JOIN exercise e ON e.id = te.exercise_id
             WHERE te.template_id = ?1
             ORDER BY te.position ASC;",
        )?;
        let items = stmt
            .query_map([template_id], row_to_template_exercise)?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(items)
    }

    // Adds an exercise at the end: 3 sets and a target of 10 reps (30 seconds for timed
    // exercises) as a starting point. No rest of its own: the routine's (or the settings') is used.
    pub fn add_template_exercise(
        &self,
        template_id: i64,
        exercise_id: String,
    ) -> Result<i64, StoreError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO template_exercise
                 (template_id, exercise_id, position, target_sets, rest_seconds, target_value)
             SELECT ?1, ?2, COALESCE(MAX(position), -1) + 1, 3, NULL,
                    (SELECT CASE log_type WHEN 'Time' THEN 30 ELSE 10 END
                     FROM exercise WHERE id = ?2)
             FROM template_exercise WHERE template_id = ?1;",
            params![template_id, exercise_id],
        )?;
        Ok(conn.last_insert_rowid())
    }

    // Chooses how this exercise of the routine is logged (weight, reps and time, in any mix
    // with reps or time). When the target changes meaning (reps <-> seconds), it starts again
    // from the usual value, because 10 reps are not 10 seconds.
    pub fn set_template_exercise_log_type(
        &self,
        item_id: i64,
        log_type: LogType,
    ) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let current: Option<String> = conn
            .query_row(
                "SELECT COALESCE(te.log_type, e.log_type)
                 FROM template_exercise te JOIN exercise e ON e.id = te.exercise_id
                 WHERE te.id = ?1;",
                [item_id],
                |row| row.get(0),
            )
            .optional()?;
        let Some(current) = current else {
            return Err(validation("template exercise not found"));
        };
        let current = parse_log_type(&current)?;
        conn.execute(
            "UPDATE template_exercise SET log_type = ?1 WHERE id = ?2;",
            params![log_type.as_str(), item_id],
        )?;
        if target_is_seconds(current) != target_is_seconds(log_type) {
            conn.execute(
                "UPDATE template_exercise SET target_value = ?1 WHERE id = ?2;",
                params![default_target(log_type), item_id],
            )?;
        }
        // Without reps there is nothing to count per side
        if !log_type_parts(log_type).reps {
            conn.execute(
                "UPDATE template_exercise SET per_side = 0 WHERE id = ?1;",
                [item_id],
            )?;
        }
        Ok(())
    }

    // Chooses whether the reps of this exercise of the routine are counted for each side (left
    // and right) or together. Only an exercise logged with reps can count them per side.
    pub fn set_template_exercise_per_side(
        &self,
        item_id: i64,
        per_side: bool,
    ) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let current: Option<String> = conn
            .query_row(
                "SELECT COALESCE(te.log_type, e.log_type)
                 FROM template_exercise te JOIN exercise e ON e.id = te.exercise_id
                 WHERE te.id = ?1;",
                [item_id],
                |row| row.get(0),
            )
            .optional()?;
        let Some(current) = current else {
            return Err(validation("template exercise not found"));
        };
        if per_side && !log_type_parts(parse_log_type(&current)?).reps {
            return Err(validation("only reps can be counted per side"));
        }
        conn.execute(
            "UPDATE template_exercise SET per_side = ?1 WHERE id = ?2;",
            params![per_side, item_id],
        )?;
        Ok(())
    }

    // Saves the order of the exercises of a routine as the user arranged them (by dragging):
    // `ids` is the whole list in the new order. Nothing changes if an id is missing, repeated
    // or from another routine.
    pub fn reorder_template_exercises(
        &self,
        template_id: i64,
        ids: Vec<i64>,
    ) -> Result<(), StoreError> {
        let mut conn = self.lock()?;
        let tx = conn.transaction()?;
        let existing: Vec<i64> = {
            let mut stmt =
                tx.prepare("SELECT id FROM template_exercise WHERE template_id = ?1;")?;
            stmt.query_map([template_id], |row| row.get(0))?
                .collect::<Result<Vec<_>, _>>()?
        };
        check_full_order(&ids, &existing, "exercise of the routine")?;
        for (position, id) in ids.iter().enumerate() {
            tx.execute(
                "UPDATE template_exercise SET position = ?1 WHERE id = ?2;",
                params![position as i64, id],
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    // The same for a RUNNING workout (only this workout changes; the routine keeps its order)
    pub fn reorder_workout_exercises(
        &self,
        workout_id: i64,
        ids: Vec<i64>,
    ) -> Result<(), StoreError> {
        let mut conn = self.lock()?;
        let tx = conn.transaction()?;
        let finished_at: Option<Option<i64>> = tx
            .query_row(
                "SELECT finished_at FROM workout WHERE id = ?1;",
                [workout_id],
                |row| row.get(0),
            )
            .optional()?;
        if !matches!(finished_at, Some(None)) {
            return Err(validation("workout not found or already finished"));
        }
        let existing: Vec<i64> = {
            let mut stmt = tx.prepare("SELECT id FROM workout_exercise WHERE workout_id = ?1;")?;
            stmt.query_map([workout_id], |row| row.get(0))?
                .collect::<Result<Vec<_>, _>>()?
        };
        check_full_order(&ids, &existing, "exercise of the workout")?;
        for (position, id) in ids.iter().enumerate() {
            tx.execute(
                "UPDATE workout_exercise SET position = ?1 WHERE id = ?2;",
                params![position as i64, id],
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    // The rest of the whole routine; None goes back to the rest of the settings
    pub fn set_template_rest(
        &self,
        template_id: i64,
        rest_seconds: Option<u32>,
    ) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let changed = conn.execute(
            "UPDATE template SET rest_seconds = ?1 WHERE id = ?2;",
            params![rest_seconds, template_id],
        )?;
        if changed == 0 {
            return Err(validation("template not found"));
        }
        Ok(())
    }

    pub fn update_template_exercise(
        &self,
        item_id: i64,
        target_sets: Option<u32>,
        target_value: Option<u32>,
        rest_seconds: Option<u32>,
    ) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let changed = conn.execute(
            "UPDATE template_exercise
             SET target_sets = ?1, target_value = ?2, rest_seconds = ?3 WHERE id = ?4;",
            params![target_sets, target_value, rest_seconds, item_id],
        )?;
        if changed == 0 {
            return Err(validation("template exercise not found"));
        }
        Ok(())
    }

    // Removes the exercise and closes the gap, so positions stay 0, 1, 2...
    pub fn remove_template_exercise(&self, item_id: i64) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let tx = conn.unchecked_transaction()?;
        let found: Option<(i64, u32)> = tx
            .query_row(
                "SELECT template_id, position FROM template_exercise WHERE id = ?1;",
                [item_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()?;
        let Some((template_id, position)) = found else {
            return Err(validation("template exercise not found"));
        };
        tx.execute("DELETE FROM template_exercise WHERE id = ?1;", [item_id])?;
        tx.execute(
            "UPDATE template_exercise SET position = position - 1
             WHERE template_id = ?1 AND position > ?2;",
            params![template_id, position],
        )?;
        tx.commit()?;
        Ok(())
    }

    // Swaps the exercise with its neighbour (up = towards the start). At the edge: nothing.
    pub fn move_template_exercise(&self, item_id: i64, up: bool) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let tx = conn.unchecked_transaction()?;
        let found: Option<(i64, i64)> = tx
            .query_row(
                "SELECT template_id, position FROM template_exercise WHERE id = ?1;",
                [item_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()?;
        let Some((template_id, position)) = found else {
            return Err(validation("template exercise not found"));
        };

        let neighbour_position = if up { position - 1 } else { position + 1 };
        let neighbour: Option<i64> = tx
            .query_row(
                "SELECT id FROM template_exercise WHERE template_id = ?1 AND position = ?2;",
                params![template_id, neighbour_position],
                |row| row.get(0),
            )
            .optional()?;

        if let Some(neighbour_id) = neighbour {
            tx.execute(
                "UPDATE template_exercise SET position = ?1 WHERE id = ?2;",
                params![neighbour_position, item_id],
            )?;
            tx.execute(
                "UPDATE template_exercise SET position = ?1 WHERE id = ?2;",
                params![position, neighbour_id],
            )?;
        }
        tx.commit()?;
        Ok(())
    }

    // Starts a workout with the exercises of the template, in order. One transaction:
    // either the workout and all its exercises exist, or nothing was created.
    pub fn start_workout_from_template(
        &self,
        template_id: i64,
        started_at: i64,
    ) -> Result<i64, StoreError> {
        let conn = self.lock()?;
        if get_active_workout(&conn)?.is_some() {
            return Err(validation("there is already an active workout"));
        }

        let tx = conn.unchecked_transaction()?;
        let name: Option<String> = tx
            .query_row(
                "SELECT name FROM template WHERE id = ?1;",
                [template_id],
                |row| row.get(0),
            )
            .optional()?;
        let Some(name) = name else {
            return Err(validation("template not found"));
        };

        tx.execute(
            "INSERT INTO workout (template_id, name, started_at) VALUES (?1, ?2, ?3);",
            params![template_id, name, started_at],
        )?;
        let workout_id = tx.last_insert_rowid();
        tx.execute(
            "INSERT INTO workout_exercise (workout_id, exercise_id, position, log_type, per_side)
             SELECT ?1, exercise_id, position, log_type, per_side FROM template_exercise
             WHERE template_id = ?2 ORDER BY position;",
            params![workout_id, template_id],
        )?;
        tx.commit()?;
        Ok(workout_id)
    }

    // Starts a new workout that repeats the most recent finished one. The copied sets are
    // NOT confirmed: they are suggestions that only count after the user confirms them.
    pub fn copy_last_workout(&self, started_at: i64) -> Result<i64, StoreError> {
        // The lock is released at the end of this block, before copy_workout takes it again
        let source: Option<i64> = {
            let conn = self.lock()?;
            conn.query_row(
                // Only workouts with at least one confirmed set: an empty one is not worth copying
                "SELECT id FROM workout
                 WHERE finished_at IS NOT NULL
                   AND EXISTS (
                       SELECT 1 FROM set_entry s
                       JOIN workout_exercise we ON we.id = s.workout_exercise_id
                       WHERE we.workout_id = workout.id AND s.confirmed = 1
                   )
                 ORDER BY finished_at DESC, id DESC LIMIT 1;",
                [],
                |row| row.get(0),
            )
            .optional()?
        };
        let Some(source_id) = source else {
            return Err(validation("there is no finished workout to copy"));
        };
        self.copy_workout(source_id, started_at)
    }

    // Starts a new workout that repeats the finished workout `source_id` (same rules as above)
    pub fn copy_workout(&self, source_id: i64, started_at: i64) -> Result<i64, StoreError> {
        let conn = self.lock()?;
        if get_active_workout(&conn)?.is_some() {
            return Err(validation("there is already an active workout"));
        }

        let tx = conn.unchecked_transaction()?;
        let source: Option<(Option<i64>, String)> = tx
            .query_row(
                "SELECT template_id, name FROM workout WHERE id = ?1 AND finished_at IS NOT NULL;",
                [source_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()?;
        let Some((template_id, name)) = source else {
            return Err(validation("there is no finished workout to copy"));
        };

        tx.execute(
            "INSERT INTO workout (template_id, name, started_at) VALUES (?1, ?2, ?3);",
            params![template_id, name, started_at],
        )?;
        let new_workout_id = tx.last_insert_rowid();

        // Read the old exercises first, then write: a statement cannot stay open while
        // we insert with the same transaction.
        #[allow(clippy::type_complexity)]
        let old_exercises: Vec<(i64, String, u32, Option<String>, String, bool)> = {
            let mut stmt = tx.prepare(
                "SELECT we.id, we.exercise_id, we.position, we.log_type,
                        COALESCE(we.log_type, e.log_type), we.per_side
                 FROM workout_exercise we JOIN exercise e ON e.id = we.exercise_id
                 WHERE we.workout_id = ?1 ORDER BY we.position, we.id;",
            )?;
            stmt.query_map([source_id], |row| {
                Ok((
                    row.get(0)?,
                    row.get(1)?,
                    row.get(2)?,
                    row.get(3)?,
                    row.get(4)?,
                    row.get(5)?,
                ))
            })?
            .collect::<Result<Vec<_>, _>>()?
        };

        for (old_id, exercise_id, position, log_type, effective_type, per_side) in old_exercises {
            tx.execute(
                "INSERT INTO workout_exercise (workout_id, exercise_id, position, log_type, per_side)
                 VALUES (?1, ?2, ?3, ?4, ?5);",
                params![new_workout_id, exercise_id, position, log_type, per_side],
            )?;
            let new_id = tx.last_insert_rowid();
            // The planned sets are the LAST ones done of this exercise (logged the same way),
            // in any workout, not only the ones of the workout being repeated: the numbers
            // belong to the exercise. The repeated workout is the fallback.
            // Done the same way too (per side or together), so the numbers fit
            let from =
                latest_entry_with_sets(&tx, &exercise_id, Some(&effective_type), Some(per_side))?
                    .unwrap_or(old_id);
            tx.execute(
                "INSERT INTO set_entry (
                     workout_exercise_id, position, set_type,
                     weight_grams, reps, duration_seconds, reps_right, logged_at, confirmed
                 )
                 SELECT ?1, position, set_type, weight_grams, reps, duration_seconds,
                        CASE WHEN ?4 THEN reps_right END, ?2, 0
                 FROM set_entry WHERE workout_exercise_id = ?3 AND confirmed = 1
                 ORDER BY position, id;",
                params![new_id, started_at, from, per_side],
            )?;
        }

        tx.commit()?;
        Ok(new_workout_id)
    }

    // Shows the starter routines in "pt" or "en" (see starter.rs). Edited routines are kept.
    pub fn localize_starter_templates(&self, language: String) -> Result<(), StoreError> {
        let conn = self.lock()?;
        crate::starter::localize_starters(&conn, &language)?;
        Ok(())
    }

    // Swaps the exercise of one entry of a RUNNING workout for another one. The sets already
    // done stay, and from now on they count for the new exercise (records, "last time"...).
    // Typical use: the machine is taken, so you do another exercise instead.
    // A set only fits an exercise logged the same way (weight + reps, only reps, or time), so
    // a different kind is accepted only while the entry has no sets yet.
    pub fn replace_workout_exercise(
        &self,
        workout_exercise_id: i64,
        new_exercise_id: String,
    ) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let (old_exercise_id, finished_at): (String, Option<i64>) = conn
            .query_row(
                "SELECT we.exercise_id, w.finished_at
                 FROM workout_exercise we JOIN workout w ON w.id = we.workout_id
                 WHERE we.id = ?1;",
                [workout_exercise_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()?
            .ok_or_else(|| validation("workout exercise not found"))?;
        if finished_at.is_some() {
            return Err(validation("workout not found or already finished"));
        }
        if old_exercise_id == new_exercise_id {
            return Ok(());
        }

        let new_exercise_type = match crate::db::get_log_type(&conn, &new_exercise_id) {
            Ok(log_type) => log_type,
            Err(rusqlite::Error::QueryReturnedNoRows) => {
                return Err(validation("exercise not found"));
            }
            Err(other) => return Err(other.into()),
        };
        // An entry that has its own way of logging (chosen in the routine) keeps it, whatever
        // the exercise is; otherwise it takes the kind of the new exercise
        let own_type: Option<String> = conn.query_row(
            "SELECT log_type FROM workout_exercise WHERE id = ?1;",
            [workout_exercise_id],
            |row| row.get(0),
        )?;
        let old_type = get_workout_exercise_log_type(&conn, workout_exercise_id)?;
        let new_type = match own_type {
            Some(text) => parse_log_type(&text)?,
            None => new_exercise_type,
        };
        if new_type != old_type {
            let sets: i64 = conn.query_row(
                "SELECT COUNT(*) FROM set_entry WHERE workout_exercise_id = ?1;",
                [workout_exercise_id],
                |row| row.get(0),
            )?;
            if sets > 0 {
                return Err(validation(
                    "the new exercise is logged differently and this one already has sets",
                ));
            }
        }

        conn.execute(
            "UPDATE workout_exercise SET exercise_id = ?1 WHERE id = ?2;",
            params![new_exercise_id, workout_exercise_id],
        )?;
        Ok(())
    }

    // Changes the order of a RUNNING workout: the entry swaps places with the one before it
    // (up) or after it. The neighbour is the nearest position, not position +/- 1, because the
    // positions of a workout may have gaps. At the edge: nothing. Only this workout changes;
    // the routine it came from keeps its order.
    pub fn move_workout_exercise(
        &self,
        workout_exercise_id: i64,
        up: bool,
    ) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let found: Option<(i64, i64, Option<i64>)> = conn
            .query_row(
                "SELECT we.workout_id, we.position, w.finished_at
                 FROM workout_exercise we JOIN workout w ON w.id = we.workout_id
                 WHERE we.id = ?1;",
                [workout_exercise_id],
                |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
            )
            .optional()?;
        let Some((workout_id, position, finished_at)) = found else {
            return Err(validation("workout exercise not found"));
        };
        if finished_at.is_some() {
            return Err(validation("workout not found or already finished"));
        }

        let neighbour_sql = if up {
            "SELECT id, position FROM workout_exercise
             WHERE workout_id = ?1 AND (position < ?2 OR (position = ?2 AND id < ?3))
             ORDER BY position DESC, id DESC LIMIT 1;"
        } else {
            "SELECT id, position FROM workout_exercise
             WHERE workout_id = ?1 AND (position > ?2 OR (position = ?2 AND id > ?3))
             ORDER BY position ASC, id ASC LIMIT 1;"
        };
        let neighbour: Option<(i64, i64)> = conn
            .query_row(
                neighbour_sql,
                params![workout_id, position, workout_exercise_id],
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()?;
        let Some((neighbour_id, neighbour_position)) = neighbour else {
            return Ok(());
        };

        let tx = conn.unchecked_transaction()?;
        // Two entries with the same position (an old database) get different ones now
        let (mine, theirs) = if neighbour_position != position {
            (neighbour_position, position)
        } else if up {
            (position, position + 1)
        } else {
            (position + 1, position)
        };
        tx.execute(
            "UPDATE workout_exercise SET position = ?1 WHERE id = ?2;",
            params![mine, workout_exercise_id],
        )?;
        tx.execute(
            "UPDATE workout_exercise SET position = ?1 WHERE id = ?2;",
            params![theirs, neighbour_id],
        )?;
        tx.commit()?;
        Ok(())
    }

    // Turns a suggested set into a real one, stamping the time it was confirmed
    pub fn confirm_set(&self, set_id: i64, confirmed_at: i64) -> Result<(), StoreError> {
        let conn = self.lock()?;
        let changed = conn.execute(
            "UPDATE set_entry SET confirmed = 1, logged_at = ?1 WHERE id = ?2;",
            params![confirmed_at, set_id],
        )?;
        if changed == 0 {
            return Err(validation("set not found"));
        }
        Ok(())
    }

    // The confirmed sets of this exercise the last time it was really done: the most recent
    // FINISHED workout where it has at least one confirmed set, whatever routine that workout
    // came from. A workout where it was added but skipped does not hide the one before.
    // `per_side` is the way it is done now: the last time it was done that same way comes
    // first, and only when it never was, the last time it was done the other way (the answer
    // says which). Empty when you never did it. Used for "last time you did ..." and to pre-fill.
    pub fn last_performance(
        &self,
        exercise_id: String,
        per_side: bool,
    ) -> Result<LastPerformance, StoreError> {
        let conn = self.lock()?;
        let same = latest_entry_with_sets(&conn, &exercise_id, None, Some(per_side))?;
        let (entry, entry_per_side) = match same {
            Some(entry) => (entry, per_side),
            None => match latest_entry_with_sets(&conn, &exercise_id, None, Some(!per_side))? {
                Some(entry) => (entry, !per_side),
                None => {
                    return Ok(LastPerformance {
                        sets: Vec::new(),
                        per_side,
                    });
                }
            },
        };
        let mut stmt = conn.prepare(
            "SELECT id, workout_exercise_id, position, set_type,
                    weight_grams, reps, duration_seconds, reps_right, logged_at, confirmed
             FROM set_entry
             WHERE workout_exercise_id = ?1 AND confirmed = 1
             ORDER BY position ASC, id ASC;",
        )?;
        let sets = stmt
            .query_map([entry], row_to_set_entry)?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(LastPerformance {
            sets,
            per_side: entry_per_side,
        })
    }
}

// The sets of the last time an exercise was done, and whether that time it was done per side.
// When that is not the way it is done now, the numbers must be read with `reps_for_mode`.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LastPerformance {
    pub sets: Vec<SetEntry>,
    pub per_side: bool,
}

// The entry (workout_exercise id) where this exercise was last really done: the most recent
// finished workout in which it has a confirmed set. With `log_type`, only an entry logged that
// way counts (its sets must fit the entry they are copied to); with `per_side`, only an entry
// done that way (per side, or reps together).
fn latest_entry_with_sets(
    conn: &rusqlite::Connection,
    exercise_id: &str,
    log_type: Option<&str>,
    per_side: Option<bool>,
) -> Result<Option<i64>, rusqlite::Error> {
    conn.query_row(
        "SELECT we.id FROM workout_exercise we
         JOIN workout w ON w.id = we.workout_id
         JOIN exercise e ON e.id = we.exercise_id
         WHERE we.exercise_id = ?1 AND w.finished_at IS NOT NULL
           AND (?2 IS NULL OR COALESCE(we.log_type, e.log_type) = ?2)
           AND (?3 IS NULL OR we.per_side = ?3)
           AND EXISTS (
               SELECT 1 FROM set_entry s
               WHERE s.workout_exercise_id = we.id AND s.confirmed = 1
           )
         ORDER BY w.finished_at DESC, w.id DESC, we.position DESC, we.id DESC LIMIT 1;",
        params![exercise_id, log_type, per_side],
        |row| row.get(0),
    )
    .optional()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::{SetType, SetValue};

    // Two catalogue exercises that always exist
    const DEADLIFT: &str = "Barbell_Deadlift";
    const SIT_UP: &str = "3_4_Sit-Up";

    fn weight_reps(kg: u32, reps: u32) -> SetValue {
        SetValue::WeightReps {
            weight_grams: kg * 1000,
            reps,
        }
    }

    // Starts a workout, logs one confirmed set of DEADLIFT, finishes it
    fn finished_workout(store: &RiseStore, started_at: i64) -> i64 {
        let workout_id = store
            .start_workout("Pull".to_string(), None, started_at)
            .expect("should start");
        let we = store
            .add_workout_exercise(workout_id, DEADLIFT.to_string())
            .expect("should add");
        store
            .add_set(
                we,
                SetType::Normal,
                weight_reps(100, 5),
                None,
                started_at + 10,
            )
            .expect("should add set");
        store
            .finish_workout(workout_id, started_at + 100)
            .expect("should finish");
        workout_id
    }

    #[test]
    fn template_lifecycle_and_ordering() {
        let store = RiseStore::open_in_memory().expect("should open");
        assert!(matches!(
            store.create_template("  ".to_string(), None, 1),
            Err(StoreError::Validation(_))
        ));

        // The starter routines are already there, so count only what this test adds
        let baseline = store.list_templates().expect("should list").len();

        let push = store
            .create_template("Test push".to_string(), Some("chest day".to_string()), 1)
            .expect("should create");
        let legs = store
            .create_template("Test legs".to_string(), None, 2)
            .expect("should create");

        // In the order they were created (the user can rearrange them), until one is a favourite
        let names: Vec<String> = store
            .list_templates()
            .expect("should list")
            .into_iter()
            .map(|t| t.name)
            .filter(|name| name.starts_with("Test"))
            .collect();
        assert_eq!(names, vec!["Test push", "Test legs"]);
        store.set_template_favorite(push, true).expect("should set");
        let first = &store.list_templates().expect("should list")[0];
        assert_eq!(first.id, push);
        assert!(first.is_favorite);

        store
            .update_template(push, "Test push A".to_string(), None)
            .expect("should update");
        assert_eq!(
            store
                .get_template(push)
                .expect("should read")
                .map(|t| t.name),
            Some("Test push A".to_string())
        );

        // Exercises keep their order, can be moved, removed, and edited
        let a = store
            .add_template_exercise(push, DEADLIFT.to_string())
            .expect("add");
        let b = store
            .add_template_exercise(push, SIT_UP.to_string())
            .expect("add");
        let ids = |s: &RiseStore| -> Vec<i64> {
            s.list_template_exercises(push)
                .expect("should list")
                .into_iter()
                .map(|e| e.id)
                .collect()
        };
        assert_eq!(ids(&store), vec![a, b]);
        store.move_template_exercise(b, true).expect("should move");
        assert_eq!(ids(&store), vec![b, a]);
        // Moving past the edge does nothing
        store
            .move_template_exercise(b, true)
            .expect("should not fail");
        assert_eq!(ids(&store), vec![b, a]);

        store
            .update_template_exercise(a, Some(5), Some(8), Some(120))
            .expect("should update");
        let items = store.list_template_exercises(push).expect("should list");
        assert_eq!(
            (
                items[1].target_sets,
                items[1].target_value,
                items[1].rest_seconds
            ),
            (Some(5), Some(8), Some(120))
        );

        store.remove_template_exercise(b).expect("should remove");
        let items = store.list_template_exercises(push).expect("should list");
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].position, 0, "the gap must be closed");

        // Deleting the template deletes its exercises too
        store.delete_template(push).expect("should delete");
        assert!(store.get_template(push).expect("should read").is_none());
        assert!(
            store
                .list_template_exercises(push)
                .expect("should list")
                .is_empty()
        );
        assert_eq!(
            store.list_templates().expect("should list").len(),
            baseline + 1
        );
        let _ = legs;
    }

    #[test]
    fn starter_routines_exist_with_targets_and_can_be_deleted() {
        let store = RiseStore::open_in_memory().expect("should open");
        let templates = store.list_templates().expect("should list");
        let names: Vec<&str> = templates.iter().map(|t| t.name.as_str()).collect();
        for expected in [
            "Push",
            "Pull",
            "Legs",
            "Flexibility",
            "Abs",
            "Knee recovery",
        ] {
            assert!(
                names.contains(&expected),
                "missing starter routine {expected}"
            );
        }

        // Every starter exercise has sets and a target; rep-based ones are 3 x 10
        let push = templates.iter().find(|t| t.name == "Push").expect("Push");
        let items = store.list_template_exercises(push.id).expect("items");
        assert!(items.len() >= 5);
        for item in &items {
            assert_eq!(item.target_sets, Some(3));
            assert_eq!(item.target_value, Some(10));
        }

        // Timed exercises use seconds instead of reps
        let flexibility = templates
            .iter()
            .find(|t| t.name == "Flexibility")
            .expect("Flexibility");
        for item in store
            .list_template_exercises(flexibility.id)
            .expect("items")
        {
            assert_eq!(item.target_value, Some(30));
        }

        // A starter routine can be deleted like any other
        store.delete_template(push.id).expect("should delete");
        assert!(store.get_template(push.id).expect("read").is_none());
    }

    #[test]
    fn starter_routines_follow_the_language_but_not_the_users_edits() {
        let store = RiseStore::open_in_memory().expect("open");
        let names = |s: &RiseStore| -> Vec<String> {
            s.list_templates()
                .expect("list")
                .into_iter()
                .map(|t| t.name)
                .collect()
        };

        store
            .localize_starter_templates("pt".to_string())
            .expect("pt");
        let pt = names(&store);
        assert!(pt.contains(&"Pernas".to_string()));
        assert!(pt.contains(&"Abdominais".to_string()));
        assert!(!pt.contains(&"Legs".to_string()));

        // And back again
        store
            .localize_starter_templates("en".to_string())
            .expect("en");
        assert!(names(&store).contains(&"Legs".to_string()));

        // A routine the user renamed keeps their name in every language
        let legs = store
            .list_templates()
            .expect("list")
            .into_iter()
            .find(|t| t.name == "Legs")
            .expect("Legs");
        store
            .update_template(legs.id, "My leg day".to_string(), legs.notes.clone())
            .expect("rename");
        store
            .localize_starter_templates("pt".to_string())
            .expect("pt");
        let after = names(&store);
        assert!(after.contains(&"My leg day".to_string()));
        assert!(!after.contains(&"Pernas".to_string()));
    }

    #[test]
    fn deleted_starter_routines_do_not_come_back() {
        let path = std::env::temp_dir().join(format!("rise_starters_{}.db", std::process::id()));
        let path_text = path.to_string_lossy().to_string();
        let _ = std::fs::remove_file(&path);

        {
            let store = RiseStore::open(path_text.clone()).expect("open");
            for template in store.list_templates().expect("list") {
                store.delete_template(template.id).expect("delete");
            }
            assert!(store.list_templates().expect("list").is_empty());
        }

        // Opening again must not create them again
        let reopened = RiseStore::open(path_text).expect("reopen");
        assert!(reopened.list_templates().expect("list").is_empty());
        drop(reopened);
        let _ = std::fs::remove_file(&path);
    }

    fn names(store: &RiseStore) -> Vec<String> {
        store
            .list_templates()
            .expect("list")
            .into_iter()
            .map(|t| t.name)
            .collect()
    }

    // The example routines get in the way of counting, so the tests start without them
    fn store_without_starters() -> RiseStore {
        let store = RiseStore::open_in_memory().expect("open");
        for template in store.list_templates().expect("list") {
            store.delete_template(template.id).expect("delete");
        }
        store
    }

    #[test]
    fn new_routines_go_to_the_end_and_reordering_is_saved() {
        let store = store_without_starters();
        let a = store.create_template("A".into(), None, 1).expect("a");
        let b = store.create_template("B".into(), None, 2).expect("b");
        let c = store.create_template("C".into(), None, 3).expect("c");
        // Creation order, not alphabetical: a name that sorts first still goes to the end
        let z = store
            .create_template("0 first?".into(), None, 4)
            .expect("z");
        assert_eq!(names(&store), vec!["A", "B", "C", "0 first?"]);

        store.reorder_templates(vec![c, a, z, b]).expect("reorder");
        assert_eq!(names(&store), vec!["C", "A", "0 first?", "B"]);

        // A routine created later still goes to the end
        store.create_template("D".into(), None, 5).expect("d");
        assert_eq!(names(&store), vec!["C", "A", "0 first?", "B", "D"]);
    }

    #[test]
    fn favourites_stay_on_top_and_can_be_reordered_among_themselves() {
        let store = store_without_starters();
        let a = store.create_template("A".into(), None, 1).expect("a");
        let b = store.create_template("B".into(), None, 2).expect("b");
        let c = store.create_template("C".into(), None, 3).expect("c");
        let d = store.create_template("D".into(), None, 4).expect("d");
        store.set_template_favorite(b, true).expect("fav");
        store.set_template_favorite(d, true).expect("fav");
        assert_eq!(names(&store), vec!["B", "D", "A", "C"]);

        // The screen sends the whole list as shown, with D moved above B
        store.reorder_templates(vec![d, b, a, c]).expect("reorder");
        assert_eq!(names(&store), vec!["D", "B", "A", "C"]);

        // Even a list that puts a normal routine first cannot push it above a favourite
        store.reorder_templates(vec![c, a, b, d]).expect("reorder");
        assert_eq!(names(&store), vec!["B", "D", "C", "A"]);
    }

    #[test]
    fn a_bad_reorder_changes_nothing() {
        let store = store_without_starters();
        let a = store.create_template("A".into(), None, 1).expect("a");
        let b = store.create_template("B".into(), None, 2).expect("b");

        // An unknown id comes after valid ones: the valid ones must not have moved
        assert!(matches!(
            store.reorder_templates(vec![b, a, 9_999]),
            Err(StoreError::Validation(_))
        ));
        assert!(matches!(
            store.reorder_templates(vec![a, a]),
            Err(StoreError::Validation(_))
        ));
        assert_eq!(names(&store), vec!["A", "B"]);
    }

    #[test]
    fn new_template_exercises_get_a_default_target() {
        let store = RiseStore::open_in_memory().expect("should open");
        let template = store
            .create_template("Targets".to_string(), None, 1)
            .expect("create");
        let reps_item = store
            .add_template_exercise(template, DEADLIFT.to_string())
            .expect("add");
        let timed_item = store
            .add_template_exercise(template, "Plank".to_string())
            .expect("add");
        let items = store.list_template_exercises(template).expect("list");
        let by_id = |id: i64| {
            items
                .iter()
                .find(|i| i.id == id)
                .expect("item")
                .target_value
        };
        assert_eq!(by_id(reps_item), Some(10));
        assert_eq!(by_id(timed_item), Some(30));
    }

    #[test]
    fn start_workout_from_template_copies_exercises_in_order() {
        let store = RiseStore::open_in_memory().expect("should open");
        let template = store
            .create_template("Full body".to_string(), None, 1)
            .expect("should create");
        store
            .add_template_exercise(template, SIT_UP.to_string())
            .expect("add");
        store
            .add_template_exercise(template, DEADLIFT.to_string())
            .expect("add");

        let workout_id = store
            .start_workout_from_template(template, 1_000)
            .expect("should start");
        let active = store.get_active_workout().expect("read").expect("active");
        assert_eq!(active.id, workout_id);
        assert_eq!(active.name, "Full body");
        assert_eq!(active.template_id, Some(template));

        let exercises = store
            .list_workout_exercises(workout_id)
            .expect("should list");
        let ids: Vec<&str> = exercises.iter().map(|e| e.exercise_id.as_str()).collect();
        assert_eq!(ids, vec![SIT_UP, DEADLIFT]);

        // Only one active workout at a time, and unknown templates are rejected
        assert!(matches!(
            store.start_workout_from_template(template, 1_001),
            Err(StoreError::Validation(_))
        ));
        store.finish_workout(workout_id, 2_000).expect("finish");
        assert!(matches!(
            store.start_workout_from_template(999, 3_000),
            Err(StoreError::Validation(_))
        ));
    }

    // A running workout with one exercise (deadlift, 100 kg x 5 done) and its entry id
    fn running_with_a_set(store: &RiseStore) -> (i64, i64) {
        let workout = store
            .start_workout("Test".to_string(), None, 1_000)
            .expect("start");
        let entry = store
            .add_workout_exercise(workout, DEADLIFT.to_string())
            .expect("add");
        store
            .add_set(entry, SetType::Normal, weight_reps(100, 5), None, 1_100)
            .expect("set");
        (workout, entry)
    }

    #[test]
    fn replacing_an_exercise_keeps_its_sets_and_position() {
        let store = RiseStore::open_in_memory().expect("open");
        let (workout, entry) = running_with_a_set(&store);
        let second = store
            .add_workout_exercise(workout, SIT_UP.to_string())
            .expect("add");

        // Another exercise logged the same way: allowed, with the sets already done
        store
            .replace_workout_exercise(entry, "Barbell_Squat".to_string())
            .expect("replace");

        let exercises = store.list_workout_exercises(workout).expect("list");
        assert_eq!(exercises.len(), 2);
        assert_eq!(exercises[0].id, entry, "same entry, same place");
        assert_eq!(exercises[0].exercise_id, "Barbell_Squat");
        assert_eq!(exercises[1].id, second);
        let sets = store.list_sets(entry).expect("sets");
        assert_eq!(sets.len(), 1);
        assert_eq!(sets[0].value, weight_reps(100, 5));

        // The sets now belong to the new exercise, so "last time" finds them there
        store.finish_workout(workout, 2_000).expect("finish");
        let last = store
            .last_performance("Barbell_Squat".to_string(), false)
            .expect("last")
            .sets;
        assert_eq!(last.len(), 1);
        let old = store
            .last_performance(DEADLIFT.to_string(), false)
            .expect("last")
            .sets;
        assert!(old.is_empty());
    }

    #[test]
    fn replacing_with_the_same_exercise_changes_nothing() {
        let store = RiseStore::open_in_memory().expect("open");
        let (workout, entry) = running_with_a_set(&store);
        store
            .replace_workout_exercise(entry, DEADLIFT.to_string())
            .expect("replace");
        let exercises = store.list_workout_exercises(workout).expect("list");
        assert_eq!(exercises[0].exercise_id, DEADLIFT);
    }

    #[test]
    fn a_differently_logged_exercise_needs_an_entry_without_sets() {
        let store = RiseStore::open_in_memory().expect("open");
        let (workout, entry) = running_with_a_set(&store);

        // Plank is a timed exercise: the 100 kg x 5 set would make no sense in it
        assert!(matches!(
            store.replace_workout_exercise(entry, "Plank".to_string()),
            Err(StoreError::Validation(_))
        ));
        let unchanged = store.list_workout_exercises(workout).expect("list");
        assert_eq!(
            unchanged[0].exercise_id, DEADLIFT,
            "a refusal changes nothing"
        );
        assert_eq!(store.list_sets(entry).expect("sets").len(), 1);

        // Without sets it is fine, whatever the kind
        let empty = store
            .add_workout_exercise(workout, SIT_UP.to_string())
            .expect("add");
        store
            .replace_workout_exercise(empty, "Plank".to_string())
            .expect("replace");
    }

    #[test]
    fn replacing_refuses_unknown_exercises_and_finished_workouts() {
        let store = RiseStore::open_in_memory().expect("open");
        let (workout, entry) = running_with_a_set(&store);

        assert!(matches!(
            store.replace_workout_exercise(entry, "does_not_exist".to_string()),
            Err(StoreError::Validation(_))
        ));
        assert!(matches!(
            store.replace_workout_exercise(9_999, SIT_UP.to_string()),
            Err(StoreError::Validation(_))
        ));

        store.finish_workout(workout, 2_000).expect("finish");
        assert!(matches!(
            store.replace_workout_exercise(entry, "Barbell_Squat".to_string()),
            Err(StoreError::Validation(_))
        ));
    }

    #[test]
    fn copied_sets_count_only_after_confirmation() {
        let store = RiseStore::open_in_memory().expect("should open");
        assert!(matches!(
            store.copy_last_workout(500),
            Err(StoreError::Validation(_))
        ));

        finished_workout(&store, 1_000);
        let copy_id = store.copy_last_workout(5_000).expect("should copy");
        let exercises = store.list_workout_exercises(copy_id).expect("list");
        assert_eq!(exercises.len(), 1);
        let sets = store.list_sets(exercises[0].id).expect("list sets");
        assert_eq!(sets.len(), 1);
        assert!(!sets[0].confirmed, "a copied set starts unconfirmed");
        assert_eq!(sets[0].value, weight_reps(100, 5));

        // An unconfirmed set does not count as "last performance"
        store.finish_workout(copy_id, 6_000).expect("finish");
        let after = store.list_sets(exercises[0].id).expect("list sets");
        assert!(after.is_empty(), "unconfirmed sets are dropped on finish");

        // Copy again, confirm this time
        let second = store.copy_last_workout(7_000).expect("should copy");
        let second_exercises = store.list_workout_exercises(second).expect("list");
        let second_sets = store.list_sets(second_exercises[0].id).expect("sets");
        store
            .confirm_set(second_sets[0].id, 7_500)
            .expect("confirm");
        let confirmed = store.list_sets(second_exercises[0].id).expect("sets");
        assert!(confirmed[0].confirmed);
        assert_eq!(confirmed[0].logged_at, 7_500);
        store.finish_workout(second, 8_000).expect("finish");
        assert_eq!(
            store.list_sets(second_exercises[0].id).expect("sets").len(),
            1
        );
    }

    #[test]
    fn new_exercises_follow_the_rest_of_the_routine_or_the_settings() {
        let store = RiseStore::open_in_memory().expect("open");
        let template = store
            .create_template("Rest".into(), None, 1)
            .expect("create");
        store
            .add_template_exercise(template, DEADLIFT.to_string())
            .expect("add");
        let items = store.list_template_exercises(template).expect("list");
        assert_eq!(items[0].rest_seconds, None, "no rest of its own");

        let rest = |s: &RiseStore| {
            s.get_template(template)
                .expect("read")
                .expect("some")
                .rest_seconds
        };
        assert_eq!(rest(&store), None);
        store.set_template_rest(template, Some(120)).expect("set");
        assert_eq!(rest(&store), Some(120));
        store.set_template_rest(template, None).expect("clear");
        assert_eq!(rest(&store), None);
        assert!(matches!(
            store.set_template_rest(9_999, Some(60)),
            Err(StoreError::Validation(_))
        ));
    }

    #[test]
    fn the_way_an_exercise_is_logged_is_chosen_per_routine_and_reaches_the_workout() {
        let store = RiseStore::open_in_memory().expect("open");
        let template = store
            .create_template("Mixed".into(), None, 1)
            .expect("create");
        let item = store
            .add_template_exercise(template, "Plank".to_string())
            .expect("add");
        let read = |s: &RiseStore| s.list_template_exercises(template).expect("list")[0].clone();
        assert_eq!(
            read(&store).log_type,
            LogType::Time,
            "its own kind at first"
        );
        assert_eq!(read(&store).target_value, Some(30));

        // A weighted plank: still a time, so the target stays in seconds
        store
            .set_template_exercise_log_type(item, LogType::WeightTime)
            .expect("set");
        assert_eq!(read(&store).log_type, LogType::WeightTime);
        assert_eq!(read(&store).target_value, Some(30));

        // Reps and time: the target becomes reps again
        store
            .set_template_exercise_log_type(item, LogType::RepsTime)
            .expect("set");
        assert_eq!(read(&store).target_value, Some(10));

        let workout = store
            .start_workout_from_template(template, 1_000)
            .expect("start");
        let entry = &store.list_workout_exercises(workout).expect("list")[0];
        assert_eq!(entry.log_type, LogType::RepsTime);

        let value = SetValue::RepsTime {
            reps: 12,
            duration_seconds: 40,
        };
        let set = store
            .add_set(entry.id, SetType::Normal, value.clone(), None, 1_100)
            .expect("set");
        assert_eq!(store.list_sets(entry.id).expect("sets")[0].value, value);
        assert_eq!(store.list_sets(entry.id).expect("sets")[0].id, set);

        // Repeating the workout keeps the choice
        store.finish_workout(workout, 2_000).expect("finish");
        let copy = store.copy_workout(workout, 3_000).expect("copy");
        assert_eq!(
            store.list_workout_exercises(copy).expect("list")[0].log_type,
            LogType::RepsTime
        );
    }

    #[test]
    fn an_entry_with_its_own_kind_keeps_it_when_the_exercise_is_replaced() {
        let store = RiseStore::open_in_memory().expect("open");
        let template = store
            .create_template("Own".into(), None, 1)
            .expect("create");
        let item = store
            .add_template_exercise(template, DEADLIFT.to_string())
            .expect("add");
        store
            .set_template_exercise_log_type(item, LogType::WeightRepsTime)
            .expect("set");
        let workout = store
            .start_workout_from_template(template, 1_000)
            .expect("start");
        let entry = store.list_workout_exercises(workout).expect("list")[0].id;
        store
            .add_set(
                entry,
                SetType::Normal,
                SetValue::WeightRepsTime {
                    weight_grams: 50_000,
                    reps: 5,
                    duration_seconds: 20,
                },
                None,
                1_100,
            )
            .expect("set");
        // A timed exercise by itself, but the entry is logged its own way: allowed
        store
            .replace_workout_exercise(entry, "Plank".to_string())
            .expect("replace");
        let after = &store.list_workout_exercises(workout).expect("list")[0];
        assert_eq!(after.exercise_id, "Plank");
        assert_eq!(after.log_type, LogType::WeightRepsTime);
    }

    #[test]
    fn the_order_of_a_running_workout_can_change() {
        let store = RiseStore::open_in_memory().expect("open");
        let workout = store.start_workout("W".into(), None, 1_000).expect("start");
        let a = store
            .add_workout_exercise(workout, DEADLIFT.to_string())
            .expect("a");
        let b = store
            .add_workout_exercise(workout, SIT_UP.to_string())
            .expect("b");
        let c = store
            .add_workout_exercise(workout, "Plank".to_string())
            .expect("c");
        let ids = |s: &RiseStore| -> Vec<i64> {
            s.list_workout_exercises(workout)
                .expect("list")
                .into_iter()
                .map(|e| e.id)
                .collect()
        };
        store.move_workout_exercise(c, true).expect("up");
        assert_eq!(ids(&store), vec![a, c, b]);
        store.move_workout_exercise(a, false).expect("down");
        assert_eq!(ids(&store), vec![c, a, b]);
        // At the edges nothing happens
        store.move_workout_exercise(c, true).expect("edge");
        store.move_workout_exercise(b, false).expect("edge");
        assert_eq!(ids(&store), vec![c, a, b]);

        // A gap in the positions (an exercise taken out) does not stop the move
        {
            let conn = store.lock().expect("lock");
            conn.execute(
                "UPDATE workout_exercise SET position = 7 WHERE id = ?1;",
                [b],
            )
            .expect("gap");
        }
        store
            .move_workout_exercise(b, true)
            .expect("up over the gap");
        assert_eq!(ids(&store), vec![c, b, a]);

        store.finish_workout(workout, 2_000).expect("finish");
        assert!(matches!(
            store.move_workout_exercise(a, true),
            Err(StoreError::Validation(_))
        ));
    }

    #[test]
    fn last_performance_uses_the_latest_finished_workout() {
        let store = RiseStore::open_in_memory().expect("should open");
        assert!(
            store
                .last_performance(DEADLIFT.to_string(), false)
                .expect("read")
                .sets
                .is_empty()
        );

        finished_workout(&store, 1_000);

        // A newer workout that is still running must not be used
        let running = store
            .start_workout("Running".to_string(), None, 5_000)
            .expect("start");
        let we = store
            .add_workout_exercise(running, DEADLIFT.to_string())
            .expect("add");
        store
            .add_set(we, SetType::Normal, weight_reps(140, 1), None, 5_010)
            .expect("set");

        let last = store
            .last_performance(DEADLIFT.to_string(), false)
            .expect("read")
            .sets;
        assert_eq!(last.len(), 1);
        assert_eq!(last[0].value, weight_reps(100, 5));
        assert!(
            store
                .last_performance(SIT_UP.to_string(), false)
                .expect("read")
                .sets
                .is_empty()
        );
    }

    #[test]
    fn a_workout_where_the_exercise_was_skipped_does_not_hide_the_last_time() {
        let store = RiseStore::open_in_memory().expect("open");
        finished_workout(&store, 1_000);

        // Another routine, later: the deadlift was in it but nothing was done
        let later = store
            .start_workout("Other".to_string(), None, 5_000)
            .expect("start");
        store
            .add_workout_exercise(later, DEADLIFT.to_string())
            .expect("add");
        store.finish_workout(later, 5_100).expect("finish");

        let last = store
            .last_performance(DEADLIFT.to_string(), false)
            .expect("read")
            .sets;
        assert_eq!(last.len(), 1);
        assert_eq!(last[0].value, weight_reps(100, 5));
    }

    #[test]
    fn repeating_a_workout_plans_the_last_numbers_of_each_exercise() {
        let store = RiseStore::open_in_memory().expect("open");
        let old = finished_workout(&store, 1_000);
        // Later, in another workout, the deadlift went up to 110 kg x 3
        let other = store
            .start_workout("Other".to_string(), None, 2_000)
            .expect("start");
        let we = store
            .add_workout_exercise(other, DEADLIFT.to_string())
            .expect("add");
        store
            .add_set(we, SetType::Normal, weight_reps(110, 3), None, 2_010)
            .expect("set");
        store.finish_workout(other, 2_100).expect("finish");

        // Repeating the OLD workout plans what was done last, not what was done in it
        let copy = store.copy_workout(old, 3_000).expect("copy");
        let entry = store.list_workout_exercises(copy).expect("list")[0].id;
        let planned = store.list_sets(entry).expect("sets");
        assert_eq!(planned.len(), 1);
        assert_eq!(planned[0].value, weight_reps(110, 3));
        assert!(!planned[0].confirmed);
    }

    #[test]
    fn exercises_of_a_routine_and_of_a_workout_are_reordered_by_a_whole_list() {
        let store = RiseStore::open_in_memory().expect("open");
        let template = store
            .create_template("Order".to_string(), None, 1)
            .expect("create");
        let a = store
            .add_template_exercise(template, DEADLIFT.to_string())
            .expect("a");
        let b = store
            .add_template_exercise(template, SIT_UP.to_string())
            .expect("b");
        let c = store
            .add_template_exercise(template, "Plank".to_string())
            .expect("c");

        store
            .reorder_template_exercises(template, vec![c, a, b])
            .expect("reorder");
        let ids: Vec<i64> = store
            .list_template_exercises(template)
            .expect("list")
            .iter()
            .map(|item| item.id)
            .collect();
        assert_eq!(ids, vec![c, a, b]);

        // A missing, repeated or foreign id changes nothing
        for bad in [vec![c, a], vec![c, a, a], vec![c, a, b, 999]] {
            assert!(matches!(
                store.reorder_template_exercises(template, bad),
                Err(StoreError::Validation(_))
            ));
        }
        let again: Vec<i64> = store
            .list_template_exercises(template)
            .expect("list")
            .iter()
            .map(|item| item.id)
            .collect();
        assert_eq!(again, vec![c, a, b]);

        // The workout gets its own order; the routine keeps its own
        let workout = store
            .start_workout_from_template(template, 1_000)
            .expect("start");
        let entries: Vec<i64> = store
            .list_workout_exercises(workout)
            .expect("list")
            .iter()
            .map(|e| e.id)
            .collect();
        let reversed: Vec<i64> = entries.iter().rev().copied().collect();
        store
            .reorder_workout_exercises(workout, reversed.clone())
            .expect("reorder workout");
        let now: Vec<i64> = store
            .list_workout_exercises(workout)
            .expect("list")
            .iter()
            .map(|e| e.id)
            .collect();
        assert_eq!(now, reversed);
        assert_eq!(
            store.list_template_exercises(template).expect("list")[0].id,
            c
        );

        // A finished workout keeps the order it was done in
        store.finish_workout(workout, 2_000).expect("finish");
        assert!(matches!(
            store.reorder_workout_exercises(workout, entries),
            Err(StoreError::Validation(_))
        ));
    }

    #[test]
    fn reps_per_side_are_chosen_in_the_routine_and_count_as_the_weaker_side() {
        let store = RiseStore::open_in_memory().expect("open");
        let template = store
            .create_template("Calves".to_string(), None, 1)
            .expect("create");
        let item = store
            .add_template_exercise(template, SIT_UP.to_string())
            .expect("add");
        let plank = store
            .add_template_exercise(template, "Plank".to_string())
            .expect("add");

        // Only an exercise with reps can count them per side
        assert!(matches!(
            store.set_template_exercise_per_side(plank, true),
            Err(StoreError::Validation(_))
        ));
        store
            .set_template_exercise_per_side(item, true)
            .expect("per side");
        assert!(store.list_template_exercises(template).expect("list")[0].per_side);

        // It reaches the workout, where a set has a left (the reps) and a right side
        let workout = store
            .start_workout_from_template(template, 1_000)
            .expect("start");
        let entry = store.list_workout_exercises(workout).expect("list")[0].clone();
        assert!(entry.per_side);
        let set = store
            .add_set(
                entry.id,
                SetType::Normal,
                SetValue::RepsOnly { reps: 15 },
                Some(12),
                1_100,
            )
            .expect("set");
        assert_eq!(
            store.list_sets(entry.id).expect("sets")[0].reps_right,
            Some(12)
        );

        // A right side needs reps on the left too, and more than 0
        assert!(matches!(
            store.add_set(
                entry.id,
                SetType::Normal,
                SetValue::RepsOnly { reps: 15 },
                Some(0),
                1_200
            ),
            Err(StoreError::Validation(_))
        ));
        assert!(matches!(
            store.add_set(
                entry.id,
                SetType::Normal,
                SetValue::Time {
                    duration_seconds: 30
                },
                Some(10),
                1_200
            ),
            Err(StoreError::Validation(_))
        ));

        // The rules count the weaker side: 12, not 15 and not 27
        store.finish_workout(workout, 2_000).expect("finish");
        let records = store
            .exercise_progress(SIT_UP.to_string(), true)
            .expect("progress")
            .records;
        assert_eq!(records.most_reps.expect("record").value, 12);
        // "Last time" keeps both sides, to fill in the next workout
        let last = store
            .last_performance(SIT_UP.to_string(), true)
            .expect("last")
            .sets;
        assert_eq!(last[0].value, SetValue::RepsOnly { reps: 15 });
        assert_eq!(last[0].reps_right, Some(12));

        // Editing the set changes both sides
        store
            .update_set(
                set,
                SetType::Normal,
                SetValue::RepsOnly { reps: 16 },
                Some(16),
            )
            .expect("edit");
        assert_eq!(
            store
                .exercise_progress(SIT_UP.to_string(), true)
                .expect("progress")
                .records
                .most_reps
                .expect("record")
                .value,
            16
        );

        // Logging it by time only takes the sides away
        store
            .set_template_exercise_log_type(item, LogType::Time)
            .expect("time");
        assert!(!store.list_template_exercises(template).expect("list")[0].per_side);
    }

    // A finished workout with SIT_UP done once, per side (left, right) or together (right None)
    fn sit_ups(store: &RiseStore, at: i64, reps: u32, right: Option<u32>) {
        let template = store
            .create_template(format!("Abs {at}"), None, at)
            .expect("create");
        let item = store
            .add_template_exercise(template, SIT_UP.to_string())
            .expect("add");
        store
            .set_template_exercise_per_side(item, right.is_some())
            .expect("way");
        let workout = store
            .start_workout_from_template(template, at)
            .expect("start");
        let entry = store.list_workout_exercises(workout).expect("list")[0].id;
        let set = store
            .add_set(
                entry,
                SetType::Normal,
                SetValue::RepsOnly { reps },
                right,
                at + 10,
            )
            .expect("set");
        // Changing the way is never a record: each way has its own numbers
        assert!(store.set_new_records(set).expect("records").is_empty());
        store.finish_workout(workout, at + 100).expect("finish");
    }

    #[test]
    fn per_side_and_together_keep_their_own_numbers() {
        let store = RiseStore::open_in_memory().expect("open");
        sit_ups(&store, 1_000, 15, Some(15));
        sit_ups(&store, 2_000, 30, None);

        // Both ways exist, and the last one was together
        let modes = store.exercise_modes(SIT_UP.to_string()).expect("modes");
        assert!(modes.together && modes.per_side && !modes.last_per_side);

        // Records apart: 15 per side, 30 together
        let most = |per_side| {
            store
                .exercise_progress(SIT_UP.to_string(), per_side)
                .expect("progress")
                .records
                .most_reps
                .expect("record")
                .value
        };
        assert_eq!((most(true), most(false)), (15, 30));

        // "Last time" is the last time it was done the same way, even if the other way is newer
        let per_side = store
            .last_performance(SIT_UP.to_string(), true)
            .expect("last");
        assert!(per_side.per_side);
        assert_eq!(per_side.sets[0].reps_right, Some(15));
        let together = store
            .last_performance(SIT_UP.to_string(), false)
            .expect("last");
        assert!(!together.per_side);
        assert_eq!(together.sets[0].value, SetValue::RepsOnly { reps: 30 });

        // A new record per side only beats the per side numbers
        sit_ups_record(&store);
    }

    // 16 per side beats 15 per side, even though 30 together is more
    fn sit_ups_record(store: &RiseStore) {
        let template = store
            .create_template("Abs record".to_string(), None, 3_000)
            .expect("create");
        let item = store
            .add_template_exercise(template, SIT_UP.to_string())
            .expect("add");
        store
            .set_template_exercise_per_side(item, true)
            .expect("way");
        let workout = store
            .start_workout_from_template(template, 3_000)
            .expect("start");
        let entry = store.list_workout_exercises(workout).expect("list")[0].id;
        let set = store
            .add_set(
                entry,
                SetType::Normal,
                SetValue::RepsOnly { reps: 16 },
                Some(16),
                3_010,
            )
            .expect("set");
        let broken = store.set_new_records(set).expect("records");
        assert_eq!(broken.len(), 1);
        assert_eq!((broken[0].value, broken[0].previous), (16, 15));
    }

    #[test]
    fn deleting_the_history_of_one_way_keeps_the_other_way_and_the_running_workout() {
        let store = RiseStore::open_in_memory().expect("open");
        sit_ups(&store, 1_000, 15, Some(15));
        sit_ups(&store, 2_000, 30, None);
        sit_ups(&store, 3_000, 28, None);

        // A workout that is still running, with the exercise done together
        let template = store
            .create_template("Abs now".to_string(), None, 4_000)
            .expect("create");
        store
            .add_template_exercise(template, SIT_UP.to_string())
            .expect("add");
        let running = store
            .start_workout_from_template(template, 4_000)
            .expect("start");
        let entry = store.list_workout_exercises(running).expect("list")[0].id;
        store
            .add_set(
                entry,
                SetType::Normal,
                SetValue::RepsOnly { reps: 20 },
                None,
                4_010,
            )
            .expect("set");

        // Together: the two finished workouts go, with their sets
        assert_eq!(
            store
                .delete_exercise_history(SIT_UP.to_string(), false)
                .expect("delete"),
            2
        );
        let together = store
            .exercise_progress(SIT_UP.to_string(), false)
            .expect("progress");
        // Only the running workout is left, with its 20 reps
        assert_eq!(together.sessions.len(), 1);
        assert_eq!(together.records.most_reps.expect("record").value, 20);

        // Per side is untouched; together is only the running workout now (the newest)
        let modes = store.exercise_modes(SIT_UP.to_string()).expect("modes");
        assert!(modes.per_side && modes.together && !modes.last_per_side);
        let per_side = store
            .exercise_progress(SIT_UP.to_string(), true)
            .expect("progress");
        assert_eq!(per_side.records.most_reps.expect("record").value, 15);

        // The running workout keeps its entry and its set
        let sets = store.list_workout_exercises(running).expect("list");
        assert_eq!(sets.len(), 1);
        assert_eq!(store.list_sets(sets[0].id).expect("sets").len(), 1);

        // Nothing left to delete the same way
        assert_eq!(
            store
                .delete_exercise_history(SIT_UP.to_string(), false)
                .expect("delete"),
            0
        );
    }

    #[test]
    fn the_other_way_is_used_only_when_this_way_was_never_done() {
        let store = RiseStore::open_in_memory().expect("open");
        sit_ups(&store, 1_000, 30, None);
        let last = store
            .last_performance(SIT_UP.to_string(), true)
            .expect("last");
        // Never done per side: the together time comes, and says so
        assert!(!last.per_side);
        assert_eq!(last.sets[0].value, SetValue::RepsOnly { reps: 30 });
        let modes = store.exercise_modes(SIT_UP.to_string()).expect("modes");
        assert!(modes.together && !modes.per_side);

        // Repeating plans the sets of the same way, falling back to the repeated workout
        let source = store.list_finished_workouts(1).expect("list")[0].id;
        let copy = store.copy_workout(source, 5_000).expect("copy");
        let entry = store.list_workout_exercises(copy).expect("list")[0].id;
        assert_eq!(
            store.list_sets(entry).expect("sets")[0].value,
            SetValue::RepsOnly { reps: 30 }
        );
    }
}
