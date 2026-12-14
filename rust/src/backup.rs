use crate::db::{StoreError, clear_user_data, enum_text, json_text};
use crate::model::{
    Category, Equipment, Force, Level, Mechanic, Muscle, validate_birth_year, validate_height_cm,
};
use crate::rules::LogType;
use rusqlite::{Connection, OptionalExtension, params};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use std::collections::HashSet;

// The version of the FILE format (not of the database). Bump it when the shape below changes,
// so an old app can refuse a newer file, and a new app knows how to read an older one.
pub const SCHEMA_VERSION: u32 = 1;

// Everything the user created, and nothing else: the catalogue is not here because the app
// already has it. The routines ARE here, starter ones included, because the user can edit or
// delete them. Rows keep their ids, so the links between them (a set belongs to a workout
// exercise, which belongs to a workout) survive the trip.
#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct Backup {
    pub schema_version: u32,
    // Unix seconds, only to show "backup of ..." to the user
    pub exported_at: i64,
    pub profile: Option<ProfileRow>,
    pub body_weights: Vec<BodyWeightRow>,
    pub custom_exercises: Vec<CustomExerciseRow>,
    pub templates: Vec<TemplateRow>,
    pub template_exercises: Vec<TemplateExerciseRow>,
    pub workouts: Vec<WorkoutRow>,
    pub workout_exercises: Vec<WorkoutExerciseRow>,
    pub sets: Vec<SetRow>,
    // Added after the first files were written: an older file simply has none
    #[serde(default)]
    pub progressions: Vec<ProgressionRow>,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct ProgressionRow {
    pub exercise_id: String,
    pub rep_min: u32,
    pub rep_max: u32,
    pub step_grams: u32,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct ProfileRow {
    pub sex: Option<String>,
    pub birth_year: Option<u32>,
    pub height_cm: Option<u32>,
    pub dumbbell_weight_mode: String,
    pub updated_at: i64,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct BodyWeightRow {
    pub weight_grams: u32,
    pub measured_at: i64,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct CustomExerciseRow {
    pub id: String,
    pub name: String,
    pub category: Category,
    pub equipment: Option<Equipment>,
    pub force: Option<Force>,
    pub level: Level,
    pub mechanic: Option<Mechanic>,
    pub primary_muscles: Vec<Muscle>,
    pub secondary_muscles: Vec<Muscle>,
    pub instructions: Vec<String>,
    pub images: Vec<String>,
    pub log_type: LogType,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct TemplateRow {
    pub id: i64,
    pub name: String,
    pub notes: Option<String>,
    pub created_at: i64,
    pub is_favorite: bool,
    // Added in 1.3.0: backups made before it have no rest for the routine
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub rest_seconds: Option<u32>,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct TemplateExerciseRow {
    pub template_id: i64,
    pub exercise_id: String,
    pub position: i64,
    pub target_sets: Option<u32>,
    pub rest_seconds: Option<u32>,
    pub target_value: Option<u32>,
    // Added in 1.3.0: how the exercise is logged in this routine (None: its own kind)
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub log_type: Option<LogType>,
    // Added in 1.4.0: reps counted for each side
    #[serde(default, skip_serializing_if = "is_false")]
    pub per_side: bool,
}

// For `skip_serializing_if`: a false flag is left out of the file, like a missing one
fn is_false(value: &bool) -> bool {
    !*value
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct WorkoutRow {
    pub id: i64,
    pub template_id: Option<i64>,
    pub name: String,
    pub started_at: i64,
    pub finished_at: Option<i64>,
    pub notes: Option<String>,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct WorkoutExerciseRow {
    pub id: i64,
    pub workout_id: i64,
    pub exercise_id: String,
    pub position: i64,
    pub notes: Option<String>,
    // Added in 1.3.0, like in TemplateExerciseRow
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub log_type: Option<LogType>,
    // Added in 1.4.0, like in TemplateExerciseRow
    #[serde(default, skip_serializing_if = "is_false")]
    pub per_side: bool,
}

#[derive(Debug, PartialEq, Serialize, Deserialize)]
pub struct SetRow {
    pub workout_exercise_id: i64,
    pub position: i64,
    pub set_type: String,
    pub weight_grams: Option<u32>,
    pub reps: Option<u32>,
    pub duration_seconds: Option<u32>,
    // Added in 1.4.0: the right side of a set counted per side (`reps` is the left side)
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reps_right: Option<u32>,
    pub logged_at: i64,
    pub confirmed: bool,
}

#[derive(Debug, thiserror::Error)]
pub enum BackupError {
    #[error("The file is not a valid backup: {0}")]
    Json(#[from] serde_json::Error),
    #[error("This backup was made by a newer version of the app (format {0})")]
    UnsupportedVersion(u64),
    #[error("Invalid backup: {0}")]
    Invalid(String),
    #[error("storage error: {0}")]
    Db(#[from] rusqlite::Error),
}

// What Kotlin sees: a database failure stays a database failure, everything else is a
// problem with the file, which the user can understand
impl From<BackupError> for StoreError {
    fn from(error: BackupError) -> Self {
        match error {
            BackupError::Db(e) => StoreError::Db(e),
            other => StoreError::Validation(other.to_string()),
        }
    }
}

fn invalid<T>(message: impl Into<String>) -> Result<T, BackupError> {
    Err(BackupError::Invalid(message.into()))
}

// ---------------------------------------------------------------- export

// Text of an enum column ("strength") back into the enum
fn parse_enum<T: DeserializeOwned>(text: &str) -> Result<T, BackupError> {
    Ok(serde_json::from_str(&format!("\"{text}\""))?)
}

fn parse_optional_enum<T: DeserializeOwned>(
    text: Option<String>,
) -> Result<Option<T>, BackupError> {
    text.as_deref().map(parse_enum).transpose()
}

// Runs a query and turns every row into a value
fn query_all<T>(
    conn: &Connection,
    sql: &str,
    map: impl Fn(&rusqlite::Row) -> Result<T, BackupError>,
) -> Result<Vec<T>, BackupError> {
    let mut statement = conn.prepare(sql)?;
    let mut rows = statement.query([])?;
    let mut result = Vec::new();
    while let Some(row) = rows.next()? {
        result.push(map(row)?);
    }
    Ok(result)
}

pub fn export(conn: &Connection, exported_at: i64) -> Result<Backup, BackupError> {
    let profile = conn
        .query_row(
            "SELECT sex, birth_year, height_cm, dumbbell_weight_mode, updated_at
             FROM user_profile WHERE id = 1;",
            [],
            |row| {
                Ok(ProfileRow {
                    sex: row.get(0)?,
                    birth_year: row.get(1)?,
                    height_cm: row.get(2)?,
                    dumbbell_weight_mode: row.get(3)?,
                    updated_at: row.get(4)?,
                })
            },
        )
        .optional()?;

    // ORDER BY id everywhere: the same data always gives the same file
    let body_weights = query_all(
        conn,
        "SELECT weight_grams, measured_at FROM body_weight_entry ORDER BY id;",
        |row| {
            Ok(BodyWeightRow {
                weight_grams: row.get(0)?,
                measured_at: row.get(1)?,
            })
        },
    )?;

    let custom_exercises = query_all(
        conn,
        "SELECT id, name, category, equipment, force, level, mechanic,
                primary_muscles, secondary_muscles, instructions, images, log_type
         FROM exercise WHERE is_custom = 1 ORDER BY id;",
        |row| {
            Ok(CustomExerciseRow {
                id: row.get(0)?,
                name: row.get(1)?,
                category: parse_enum(&row.get::<_, String>(2)?)?,
                equipment: parse_optional_enum(row.get(3)?)?,
                force: parse_optional_enum(row.get(4)?)?,
                level: parse_enum(&row.get::<_, String>(5)?)?,
                mechanic: parse_optional_enum(row.get(6)?)?,
                // These columns hold JSON arrays as text
                primary_muscles: serde_json::from_str(&row.get::<_, String>(7)?)?,
                secondary_muscles: serde_json::from_str(&row.get::<_, String>(8)?)?,
                instructions: serde_json::from_str(&row.get::<_, String>(9)?)?,
                images: serde_json::from_str(&row.get::<_, String>(10)?)?,
                log_type: parse_enum(&row.get::<_, String>(11)?)?,
            })
        },
    )?;

    let templates = query_all(
        conn,
        "SELECT id, name, notes, created_at, is_favorite, rest_seconds
         FROM template ORDER BY sort_order, id;",
        |row| {
            Ok(TemplateRow {
                id: row.get(0)?,
                name: row.get(1)?,
                notes: row.get(2)?,
                created_at: row.get(3)?,
                is_favorite: row.get(4)?,
                rest_seconds: row.get(5)?,
            })
        },
    )?;

    let template_exercises = query_all(
        conn,
        "SELECT template_id, exercise_id, position, target_sets, rest_seconds, target_value,
                log_type, per_side
         FROM template_exercise ORDER BY id;",
        |row| {
            Ok(TemplateExerciseRow {
                template_id: row.get(0)?,
                exercise_id: row.get(1)?,
                position: row.get(2)?,
                target_sets: row.get(3)?,
                rest_seconds: row.get(4)?,
                target_value: row.get(5)?,
                log_type: parse_optional_enum(row.get(6)?)?,
                per_side: row.get(7)?,
            })
        },
    )?;

    let workouts = query_all(
        conn,
        "SELECT id, template_id, name, started_at, finished_at, notes FROM workout ORDER BY id;",
        |row| {
            Ok(WorkoutRow {
                id: row.get(0)?,
                template_id: row.get(1)?,
                name: row.get(2)?,
                started_at: row.get(3)?,
                finished_at: row.get(4)?,
                notes: row.get(5)?,
            })
        },
    )?;

    let workout_exercises = query_all(
        conn,
        "SELECT id, workout_id, exercise_id, position, notes, log_type, per_side
         FROM workout_exercise ORDER BY id;",
        |row| {
            Ok(WorkoutExerciseRow {
                id: row.get(0)?,
                workout_id: row.get(1)?,
                exercise_id: row.get(2)?,
                position: row.get(3)?,
                notes: row.get(4)?,
                log_type: parse_optional_enum(row.get(5)?)?,
                per_side: row.get(6)?,
            })
        },
    )?;

    let sets = query_all(
        conn,
        "SELECT workout_exercise_id, position, set_type, weight_grams, reps,
                duration_seconds, logged_at, confirmed, reps_right
         FROM set_entry ORDER BY id;",
        |row| {
            Ok(SetRow {
                workout_exercise_id: row.get(0)?,
                position: row.get(1)?,
                set_type: row.get(2)?,
                weight_grams: row.get(3)?,
                reps: row.get(4)?,
                duration_seconds: row.get(5)?,
                logged_at: row.get(6)?,
                confirmed: row.get(7)?,
                reps_right: row.get(8)?,
            })
        },
    )?;

    let progressions = query_all(
        conn,
        "SELECT exercise_id, rep_min, rep_max, step_grams
         FROM exercise_progression ORDER BY exercise_id;",
        |row| {
            Ok(ProgressionRow {
                exercise_id: row.get(0)?,
                rep_min: row.get(1)?,
                rep_max: row.get(2)?,
                step_grams: row.get(3)?,
            })
        },
    )?;

    Ok(Backup {
        schema_version: SCHEMA_VERSION,
        exported_at,
        profile,
        body_weights,
        custom_exercises,
        templates,
        template_exercises,
        workouts,
        workout_exercises,
        sets,
        progressions,
    })
}

pub fn export_json(conn: &Connection, exported_at: i64) -> Result<String, StoreError> {
    let backup = export(conn, exported_at)?;
    // Pretty printed: a bit bigger, but a person can open and read the file
    let text = serde_json::to_string_pretty(&backup).map_err(BackupError::from)?;
    Ok(text)
}

// ---------------------------------------------------------------- import

// Checks everything BEFORE anything is written. The rules are the ones the database would
// enforce, plus the ones it cannot (a value out of range, a set without reps or time).
pub fn validate(conn: &Connection, backup: &Backup) -> Result<(), BackupError> {
    if backup.schema_version == 0 || backup.schema_version > SCHEMA_VERSION {
        return Err(BackupError::UnsupportedVersion(
            backup.schema_version.into(),
        ));
    }

    if let Some(profile) = &backup.profile {
        if let Some(sex) = &profile.sex
            && sex != "Male"
            && sex != "Female"
        {
            return invalid(format!("unknown sex \"{sex}\""));
        }
        if profile.dumbbell_weight_mode != "PerDumbbell" && profile.dumbbell_weight_mode != "Total"
        {
            return invalid("unknown dumbbell mode");
        }
        if let Some(year) = profile.birth_year
            && !u16::try_from(year).is_ok_and(|y| validate_birth_year(y, 2200))
        {
            return invalid("birth year out of range");
        }
        if let Some(height) = profile.height_cm
            && !u16::try_from(height).is_ok_and(validate_height_cm)
        {
            return invalid("height out of range");
        }
    }

    if backup.body_weights.iter().any(|w| w.weight_grams == 0) {
        return invalid("a body weight is zero");
    }

    // Exercise ids the file may point to: the catalogue of THIS app, plus its own custom ones
    let mut exercise_ids: HashSet<String> = HashSet::new();
    {
        let mut statement = conn.prepare("SELECT id FROM exercise WHERE is_custom = 0;")?;
        for id in statement.query_map([], |row| row.get::<_, String>(0))? {
            exercise_ids.insert(id?);
        }
    }
    for exercise in &backup.custom_exercises {
        if !exercise.id.starts_with("custom_") {
            return invalid(format!("custom exercise \"{}\" has a bad id", exercise.id));
        }
        // insert() returns false when the id was already there: catalogue clash or duplicate
        if !exercise_ids.insert(exercise.id.clone()) {
            return invalid(format!("exercise id \"{}\" appears twice", exercise.id));
        }
        if exercise.name.trim().is_empty() {
            return invalid("a custom exercise has no name");
        }
    }

    let mut template_ids: HashSet<i64> = HashSet::new();
    for template in &backup.templates {
        if !template_ids.insert(template.id) {
            return invalid(format!("template id {} appears twice", template.id));
        }
    }
    for item in &backup.template_exercises {
        if !template_ids.contains(&item.template_id) {
            return invalid(format!(
                "an exercise points to missing template {}",
                item.template_id
            ));
        }
        if !exercise_ids.contains(&item.exercise_id) {
            return invalid(format!(
                "unknown exercise \"{}\" in a template",
                item.exercise_id
            ));
        }
    }

    let mut workout_ids: HashSet<i64> = HashSet::new();
    let mut active_workouts = 0;
    for workout in &backup.workouts {
        if !workout_ids.insert(workout.id) {
            return invalid(format!("workout id {} appears twice", workout.id));
        }
        if let Some(template_id) = workout.template_id
            && !template_ids.contains(&template_id)
        {
            return invalid(format!(
                "workout {} points to a missing template",
                workout.id
            ));
        }
        match workout.finished_at {
            None => active_workouts += 1,
            Some(finished) if finished < workout.started_at => {
                return invalid(format!("workout {} ends before it starts", workout.id));
            }
            Some(_) => {}
        }
    }
    // The app has one workout in progress at a time
    if active_workouts > 1 {
        return invalid("more than one workout in progress");
    }

    let mut workout_exercise_ids: HashSet<i64> = HashSet::new();
    for item in &backup.workout_exercises {
        if !workout_exercise_ids.insert(item.id) {
            return invalid(format!("workout exercise id {} appears twice", item.id));
        }
        if !workout_ids.contains(&item.workout_id) {
            return invalid(format!("workout exercise {} has no workout", item.id));
        }
        if !exercise_ids.contains(&item.exercise_id) {
            return invalid(format!(
                "unknown exercise \"{}\" in a workout",
                item.exercise_id
            ));
        }
    }

    let mut progression_ids: HashSet<&str> = HashSet::new();
    for p in &backup.progressions {
        if !exercise_ids.contains(&p.exercise_id) {
            return invalid(format!(
                "unknown exercise \"{}\" in a rep range",
                p.exercise_id
            ));
        }
        if !progression_ids.insert(p.exercise_id.as_str()) {
            return invalid(format!("exercise \"{}\" has two rep ranges", p.exercise_id));
        }
        let settings = crate::exercise_settings::ProgressionSettings {
            rep_min: p.rep_min,
            rep_max: p.rep_max,
            step_grams: p.step_grams,
        };
        if crate::exercise_settings::validate_progression(&settings).is_err() {
            return invalid(format!("a bad rep range for \"{}\"", p.exercise_id));
        }
    }

    for set in &backup.sets {
        if !workout_exercise_ids.contains(&set.workout_exercise_id) {
            return invalid("a set has no exercise");
        }
        if set.set_type != "Normal" && set.set_type != "WarmUp" {
            return invalid(format!("unknown set type \"{}\"", set.set_type));
        }
        // Same rule as validate_set_value: a set needs repetitions or a time
        let has_reps = set.reps.is_some_and(|reps| reps > 0);
        let has_time = set.duration_seconds.is_some_and(|seconds| seconds > 0);
        if !has_reps && !has_time {
            return invalid("a set has neither repetitions nor time");
        }
        // Same rule as validate_set: a right side needs reps on the left side, and both > 0
        if set.reps_right.is_some_and(|right| right == 0 || !has_reps) {
            return invalid("a set has a bad right side");
        }
    }

    Ok(())
}

// Replaces all the user data with the backup. Order: parse, validate, and only then write,
// inside ONE transaction. If anything fails, the transaction is dropped without commit and
// SQLite undoes it: the database stays exactly as it was.
pub fn import(conn: &mut Connection, json: &str) -> Result<(), BackupError> {
    // Read the version first: a file from a newer app may have a shape we cannot parse, and
    // "needs a newer app" is a much better message than "missing field"
    let value: serde_json::Value = serde_json::from_str(json)?;
    let version = value
        .get("schema_version")
        .and_then(|v| v.as_u64())
        .ok_or_else(|| BackupError::Invalid("schema_version is missing".to_string()))?;
    if version == 0 || version > u64::from(SCHEMA_VERSION) {
        return Err(BackupError::UnsupportedVersion(version));
    }
    let backup: Backup = serde_json::from_value(value)?;
    validate(conn, &backup)?;

    let tx = conn.transaction()?;
    clear_user_data(&tx)?;

    for e in &backup.custom_exercises {
        tx.execute(
            "INSERT INTO exercise (
                id, name, category, equipment, force, level, mechanic,
                primary_muscles, secondary_muscles, instructions, images, log_type, is_custom
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, 1);",
            params![
                e.id,
                e.name,
                enum_text(&e.category)?,
                e.equipment.as_ref().map(enum_text).transpose()?,
                e.force.as_ref().map(enum_text).transpose()?,
                enum_text(&e.level)?,
                e.mechanic.as_ref().map(enum_text).transpose()?,
                json_text(&e.primary_muscles)?,
                json_text(&e.secondary_muscles)?,
                json_text(&e.instructions)?,
                json_text(&e.images)?,
                enum_text(&e.log_type)?,
            ],
        )?;
    }
    for p in &backup.progressions {
        tx.execute(
            "INSERT INTO exercise_progression (exercise_id, rep_min, rep_max, step_grams)
             VALUES (?1, ?2, ?3, ?4);",
            params![p.exercise_id, p.rep_min, p.rep_max, p.step_grams],
        )?;
    }
    for t in &backup.templates {
        tx.execute(
            "INSERT INTO template (id, name, notes, created_at, is_favorite, rest_seconds)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6);",
            params![
                t.id,
                t.name,
                t.notes,
                t.created_at,
                t.is_favorite,
                t.rest_seconds
            ],
        )?;
    }
    for t in &backup.template_exercises {
        tx.execute(
            "INSERT INTO template_exercise
                 (template_id, exercise_id, position, target_sets, rest_seconds, target_value,
                  log_type, per_side)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8);",
            params![
                t.template_id,
                t.exercise_id,
                t.position,
                t.target_sets,
                t.rest_seconds,
                t.target_value,
                t.log_type.map(LogType::as_str),
                t.per_side
            ],
        )?;
    }
    for w in &backup.workouts {
        tx.execute(
            "INSERT INTO workout (id, template_id, name, started_at, finished_at, notes)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6);",
            params![
                w.id,
                w.template_id,
                w.name,
                w.started_at,
                w.finished_at,
                w.notes
            ],
        )?;
    }
    for w in &backup.workout_exercises {
        tx.execute(
            "INSERT INTO workout_exercise
                 (id, workout_id, exercise_id, position, notes, log_type, per_side)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7);",
            params![
                w.id,
                w.workout_id,
                w.exercise_id,
                w.position,
                w.notes,
                w.log_type.map(LogType::as_str),
                w.per_side
            ],
        )?;
    }
    for s in &backup.sets {
        tx.execute(
            "INSERT INTO set_entry (workout_exercise_id, position, set_type, weight_grams,
                                    reps, duration_seconds, logged_at, confirmed, reps_right)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9);",
            params![
                s.workout_exercise_id,
                s.position,
                s.set_type,
                s.weight_grams,
                s.reps,
                s.duration_seconds,
                s.logged_at,
                s.confirmed,
                s.reps_right
            ],
        )?;
    }
    for w in &backup.body_weights {
        tx.execute(
            "INSERT INTO body_weight_entry (weight_grams, measured_at) VALUES (?1, ?2);",
            params![w.weight_grams, w.measured_at],
        )?;
    }
    if let Some(p) = &backup.profile {
        tx.execute(
            "INSERT INTO user_profile (id, sex, birth_year, height_cm, dumbbell_weight_mode, updated_at)
             VALUES (1, ?1, ?2, ?3, ?4, ?5);",
            params![p.sex, p.birth_year, p.height_cm, p.dumbbell_weight_mode, p.updated_at],
        )?;
    }

    tx.commit()?;
    Ok(())
}

pub fn import_json(conn: &mut Connection, json: &str) -> Result<(), StoreError> {
    Ok(import(conn, json)?)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::db::{create_custom_exercise, open_in_memory};
    use crate::model::NewExercise;

    // A database with a bit of everything the user can create
    fn database_with_user_data() -> Connection {
        let conn = open_in_memory().expect("open");
        create_custom_exercise(
            &conn,
            &NewExercise::simple("My Curl", LogType::WeightReps, vec![Muscle::Biceps]),
        )
        .expect("custom exercise");
        conn.execute_batch(
            "INSERT INTO template (name, notes, created_at, is_favorite) VALUES ('Mine', 'n', 5, 1);
             INSERT INTO template_exercise
                 (template_id, exercise_id, position, target_sets, rest_seconds, target_value)
                 VALUES (7, 'Superman', 0, 3, 60, 30);
             INSERT INTO workout (template_id, name, started_at, finished_at, notes)
                 VALUES (7, 'done', 10, 20, 'good one');
             INSERT INTO workout (name, started_at) VALUES ('in progress', 30);
             INSERT INTO workout_exercise (workout_id, exercise_id, position, notes)
                 VALUES (1, 'Superman', 0, NULL), (1, 'custom_my_curl', 1, 'x');
             INSERT INTO set_entry (workout_exercise_id, position, set_type, weight_grams,
                                    reps, duration_seconds, logged_at, confirmed)
                 VALUES (1, 0, 'Normal', NULL, NULL, 30, 11, 1),
                        (2, 0, 'WarmUp', 20000, 10, NULL, 12, 0);
             -- 1.4.0: the curl counted per side, 10 left and 9 right
             UPDATE workout_exercise SET per_side = 1 WHERE id = 2;
             UPDATE set_entry SET reps_right = 9 WHERE workout_exercise_id = 2;
             INSERT INTO body_weight_entry (weight_grams, measured_at) VALUES (72500, 1);
             INSERT INTO exercise_progression (exercise_id, rep_min, rep_max, step_grams)
                 VALUES ('Superman', 6, 10, 1250);
             INSERT INTO user_profile (id, sex, birth_year, height_cm, dumbbell_weight_mode, updated_at)
                 VALUES (1, 'Male', 1990, 180, 'Total', 9);",
        )
        .expect("user data");
        conn
    }

    #[test]
    fn a_backup_survives_json_and_back() {
        let original = export(&database_with_user_data(), 1_700_000_000).expect("export");
        let text = serde_json::to_string_pretty(&original).expect("serialize");
        let back: Backup = serde_json::from_str(&text).expect("deserialize");
        assert_eq!(back, original);
        assert!(text.contains("\"schema_version\": 1"));
    }

    #[test]
    fn export_then_import_into_another_database_gives_the_same_data() {
        let source = database_with_user_data();
        let json = export_json(&source, 42).expect("export");

        // A brand new database: it only has the catalogue and the starter routines
        let mut target = open_in_memory().expect("open");
        import(&mut target, &json).expect("import");

        let before = export(&source, 42).expect("export source");
        let after = export(&target, 42).expect("export target");
        assert_eq!(after, before);
        // Sanity: the data really was there
        assert_eq!(after.sets.len(), 2);
        assert_eq!(after.custom_exercises.len(), 1);
        assert_eq!(after.templates.len(), 7);
        assert_eq!(after.progressions.len(), 1);
    }

    #[test]
    fn a_file_from_before_rep_ranges_still_imports() {
        let mut value = valid_value();
        value
            .as_object_mut()
            .expect("object")
            .remove("progressions");
        let mut target = open_in_memory().expect("open");
        import(&mut target, &value.to_string()).expect("import");
        assert!(export(&target, 1).expect("export").progressions.is_empty());
    }

    #[test]
    fn a_bad_rep_range_changes_nothing() {
        let mut value = valid_value();
        value["progressions"][0]["rep_min"] = 20.into();
        assert_rejected_and_unchanged(&value.to_string());

        let mut value = valid_value();
        value["progressions"][0]["exercise_id"] = "No_Such_Exercise".into();
        assert_rejected_and_unchanged(&value.to_string());
    }

    #[test]
    fn importing_replaces_what_was_there() {
        let json = export_json(&database_with_user_data(), 1).expect("export");

        // The target has other data, which must disappear
        let mut target = database_with_user_data();
        target
            .execute_batch(
                "INSERT INTO body_weight_entry (weight_grams, measured_at) VALUES (1, 2);",
            )
            .expect("extra");
        import(&mut target, &json).expect("import");

        let weights: u32 = target
            .query_row("SELECT COUNT(*) FROM body_weight_entry;", [], |row| {
                row.get(0)
            })
            .expect("count");
        assert_eq!(weights, 1);
    }

    // Tries to import a broken file and checks that the database did not change at all
    fn assert_rejected_and_unchanged(json: &str) {
        let mut conn = database_with_user_data();
        let before = export(&conn, 0).expect("export before");
        assert!(import(&mut conn, json).is_err(), "should be rejected");
        let after = export(&conn, 0).expect("export after");
        assert_eq!(after, before, "the database must not change");
    }

    // The valid backup of the sample database, as a JSON value to tamper with
    fn valid_value() -> serde_json::Value {
        let json = export_json(&database_with_user_data(), 0).expect("export");
        serde_json::from_str(&json).expect("value")
    }

    #[test]
    fn a_file_that_is_not_json_changes_nothing() {
        assert_rejected_and_unchanged("this is not a backup");
        assert_rejected_and_unchanged("");
        assert_rejected_and_unchanged("{}");
    }

    #[test]
    fn a_newer_format_changes_nothing() {
        let mut value = valid_value();
        value["schema_version"] = 99.into();
        assert_rejected_and_unchanged(&value.to_string());
    }

    #[test]
    fn broken_links_change_nothing() {
        // A set that points to a workout exercise which does not exist
        let mut value = valid_value();
        value["sets"][0]["workout_exercise_id"] = 999.into();
        assert_rejected_and_unchanged(&value.to_string());

        // A workout exercise with an exercise that is not in the catalogue
        let mut value = valid_value();
        value["workout_exercises"][0]["exercise_id"] = "No_Such_Exercise".into();
        assert_rejected_and_unchanged(&value.to_string());

        // A set with no reps and no time
        let mut value = valid_value();
        value["sets"][0]["duration_seconds"] = serde_json::Value::Null;
        assert_rejected_and_unchanged(&value.to_string());

        // Two workouts in progress
        let mut value = valid_value();
        value["workouts"][0]["finished_at"] = serde_json::Value::Null;
        assert_rejected_and_unchanged(&value.to_string());
    }
}
