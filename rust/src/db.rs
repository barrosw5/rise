use crate::catalog::{load_exercises, matches_filters};
use crate::model::{
    BodyWeightEntry, DumbbellWeightMode, SetEntry, SetType, SetValue, Sex, UserProfile, Workout,
    WorkoutExercise, validate_birth_year, validate_height_cm, validate_set_value,
};
use crate::model::{Category, Equipment, Exercise, Force, Level, Mechanic, Muscle, NewExercise};
use crate::rules::{LogType, log_type};
use rusqlite::{Connection, OptionalExtension};
use std::hash::{DefaultHasher, Hash, Hasher};
use std::path::Path;
use std::sync::Mutex;

const MIGRATION_001: &str = include_str!("../migrations/001_init.sql");
const MIGRATION_002: &str = include_str!("../migrations/002_templates_and_confirmed_sets.sql");
const MIGRATION_003: &str = include_str!("../migrations/003_template_targets.sql");
// Runs on every open (it is written with IF NOT EXISTS), not through `user_version`
const MIGRATION_004: &str = include_str!("../migrations/004_exercise_progression.sql");
// Runs once: when the `template` table has no `sort_order` column yet (see `migrate`)
const MIGRATION_005: &str = include_str!("../migrations/005_template_order.sql");
// Runs once: when `template_exercise` has no `log_type` column yet (see `migrate`)
const MIGRATION_006: &str = include_str!("../migrations/006_log_types_and_rest.sql");
// Runs once: when `set_entry` has no `reps_right` column yet (see `migrate`)
const MIGRATION_007: &str = include_str!("../migrations/007_reps_per_side.sql");

// The reps a set counts for in the rules (records, 1RM, volume), for a set aliased `s`. A set
// counted per side counts as its weaker side: a record needs both sides to reach it.
pub(crate) const COUNTED_REPS_SQL: &str = "MIN(s.reps, COALESCE(s.reps_right, s.reps))";

// Helper that opens a connection and configures it
fn configure_connection(mut conn: Connection) -> Result<Connection, rusqlite::Error> {
    conn.execute_batch("PRAGMA foreign_keys = ON;")?;
    migrate(&conn)?;
    seed_bundled_data(&mut conn)?;
    // After the exercises: the starter routines point at catalogue exercises
    crate::starter::seed_starter_templates(&conn)?;
    Ok(conn)
}

pub fn open_in_memory() -> Result<Connection, rusqlite::Error> {
    let conn = Connection::open_in_memory()?;
    configure_connection(conn)
}

pub fn open_path<P: AsRef<Path>>(path: P) -> Result<Connection, rusqlite::Error> {
    let conn = Connection::open(path)?;
    configure_connection(conn)
}

pub fn migrate(conn: &Connection) -> Result<(), rusqlite::Error> {
    let current_version: u32 = conn.query_row("PRAGMA user_version;", [], |row| row.get(0))?;

    if current_version < 1 {
        conn.execute_batch(MIGRATION_001)?;
    }
    if current_version < 2 {
        // ALTER TABLE ADD COLUMN cannot run twice, so the version check above is essential.
        // The transaction makes both columns appear together, or neither.
        conn.execute_batch(&format!("BEGIN;\n{MIGRATION_002}\nCOMMIT;"))?;
    }
    if current_version < 3 {
        conn.execute_batch(&format!("BEGIN;\n{MIGRATION_003}\nCOMMIT;"))?;
    }
    // Safe to repeat: the table is only created when it is missing
    conn.execute_batch(MIGRATION_004)?;
    // ALTER TABLE cannot run twice, and the version number is taken (the starter routines use
    // 4), so the database itself is asked whether the column is already there
    let has_sort_order: u32 = conn.query_row(
        "SELECT COUNT(*) FROM pragma_table_info('template') WHERE name = 'sort_order';",
        [],
        |row| row.get(0),
    )?;
    if has_sort_order == 0 {
        conn.execute_batch(&format!(
            "BEGIN;
{MIGRATION_005}
COMMIT;"
        ))?;
    }
    // Same idea as above: the columns themselves say whether 006 already ran
    let has_log_type: u32 = conn.query_row(
        "SELECT COUNT(*) FROM pragma_table_info('template_exercise') WHERE name = 'log_type';",
        [],
        |row| row.get(0),
    )?;
    if has_log_type == 0 {
        conn.execute_batch(&format!("BEGIN;\n{MIGRATION_006}\nCOMMIT;"))?;
    }
    let has_reps_right: u32 = conn.query_row(
        "SELECT COUNT(*) FROM pragma_table_info('set_entry') WHERE name = 'reps_right';",
        [],
        |row| row.get(0),
    )?;
    if has_reps_right == 0 {
        conn.execute_batch(&format!("BEGIN;\n{MIGRATION_007}\nCOMMIT;"))?;
    }

    Ok(())
}

// Key of the fingerprint in the `app_meta` table
const BUNDLED_DATA_KEY: &str = "bundled_data_hash";

// A short fingerprint of the two files that come inside the app (the catalogue and its
// Portuguese translation). The same text always gives the same fingerprint.
fn bundled_data_fingerprint() -> String {
    let mut hasher = DefaultHasher::new();
    crate::catalog::EXERCISES_JSON.hash(&mut hasher);
    crate::translations::PORTUGUESE.hash(&mut hasher);
    format!("{:016x}", hasher.finish())
}

// Copies the catalogue and the translations into the database, but only when the files that
// came with the app are not the ones copied the last time. Before this, every launch parsed
// 1.7 MB of JSON and rewrote 876 + 876 rows, even when nothing had changed.
fn seed_bundled_data(conn: &mut Connection) -> Result<(), rusqlite::Error> {
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS app_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);",
    )?;
    let fingerprint = bundled_data_fingerprint();
    let saved: Option<String> = conn
        .query_row(
            "SELECT value FROM app_meta WHERE key = ?1;",
            [BUNDLED_DATA_KEY],
            |row| row.get(0),
        )
        .optional()?;
    if saved.as_deref() == Some(fingerprint.as_str()) {
        return Ok(());
    }

    seed_exercises(conn)?;
    crate::translations::seed_translations(conn)?;
    // Written last: if the app dies halfway, the next launch simply does it again
    conn.execute(
        "INSERT INTO app_meta (key, value) VALUES (?1, ?2)
         ON CONFLICT(key) DO UPDATE SET value = excluded.value;",
        rusqlite::params![BUNDLED_DATA_KEY, fingerprint],
    )?;
    Ok(())
}

pub fn seed_exercises(conn: &mut Connection) -> Result<(), rusqlite::Error> {
    let exercises =
        load_exercises().map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
    let tx = conn.transaction()?;

    {
        let mut stmt = tx.prepare_cached(
                    "INSERT OR IGNORE INTO exercise (
                        id, name, category, equipment, force, level, mechanic,
                        primary_muscles, secondary_muscles, instructions, images, log_type, is_custom
                    ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, 0);"
                )?;

        for ex in &exercises {
            let log_t = log_type(ex).as_str();

            let primary_muscles = serde_json::to_string(&ex.primary_muscles)
                .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
            let secondary_muscles = serde_json::to_string(&ex.secondary_muscles)
                .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
            let instructions = serde_json::to_string(&ex.instructions)
                .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
            let images = serde_json::to_string(&ex.images)
                .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;

            let category_str = serde_json::to_string(&ex.category)
                .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
            let level_str = serde_json::to_string(&ex.level)
                .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;

            stmt.execute(rusqlite::params![
                ex.id,
                ex.name,
                category_str.trim_matches('"'),
                ex.equipment.as_ref().map(|e| serde_json::to_string(e)
                    .unwrap_or_default()
                    .trim_matches('"')
                    .to_string()),
                ex.force.as_ref().map(|f| serde_json::to_string(f)
                    .unwrap_or_default()
                    .trim_matches('"')
                    .to_string()),
                level_str.trim_matches('"'),
                ex.mechanic.as_ref().map(|m| serde_json::to_string(m)
                    .unwrap_or_default()
                    .trim_matches('"')
                    .to_string()),
                primary_muscles,
                secondary_muscles,
                instructions,
                images,
                log_t,
            ])?;
        }
    }

    tx.commit()?;
    Ok(())
}

// Reads how the sets of an exercise are logged (stored as text in the exercise table)
pub fn get_log_type(conn: &Connection, exercise_id: &str) -> Result<LogType, rusqlite::Error> {
    let text: String = conn.query_row(
        "SELECT log_type FROM exercise WHERE id = ?1;",
        [exercise_id],
        |row| row.get(0),
    )?;

    parse_log_type(&text)
}

// The text of a log_type column as a LogType (an unknown text is a broken row)
pub(crate) fn parse_log_type(text: &str) -> Result<LogType, rusqlite::Error> {
    LogType::parse(text).ok_or_else(|| {
        rusqlite::Error::FromSqlConversionFailure(
            0,
            rusqlite::types::Type::Text,
            format!("unknown log type: {text}").into(),
        )
    })
}

// How the sets of one entry of a workout are logged: its own choice, or the exercise's kind
pub fn get_workout_exercise_log_type(
    conn: &Connection,
    workout_exercise_id: i64,
) -> Result<LogType, rusqlite::Error> {
    let text: String = conn.query_row(
        "SELECT COALESCE(we.log_type, e.log_type)
         FROM workout_exercise we JOIN exercise e ON e.id = we.exercise_id
         WHERE we.id = ?1;",
        [workout_exercise_id],
        |row| row.get(0),
    )?;
    parse_log_type(&text)
}

pub fn count_exercises(conn: &Connection) -> Result<u32, rusqlite::Error> {
    conn.query_row("SELECT COUNT(*) FROM exercise;", [], |row| row.get(0))
}

// `language` is "pt" or "en". Without a translation, the English text is used.
pub fn get_exercise(
    conn: &Connection,
    id: &str,
    language: &str,
) -> Result<Exercise, rusqlite::Error> {
    conn.query_row(
        "SELECT e.id, COALESCE(t.name, e.name) AS name, e.category, e.equipment, e.force,
                e.level, e.mechanic, e.primary_muscles, e.secondary_muscles,
                COALESCE(t.instructions, e.instructions) AS instructions,
                e.images, e.log_type, e.is_custom
         FROM exercise e
         LEFT JOIN exercise_translation t ON t.exercise_id = e.id AND t.language = ?2
         WHERE e.id = ?1;",
        rusqlite::params![id, language],
        row_to_exercise,
    )
}

// Helper function to read an Exercise from an SQL Row
fn row_to_exercise(row: &rusqlite::Row) -> Result<Exercise, rusqlite::Error> {
    let id: String = row.get("id")?;
    let name: String = row.get("name")?;
    let category_str: String = row.get("category")?;
    let equipment_str: Option<String> = row.get("equipment")?;
    let force_str: Option<String> = row.get("force")?;
    let level_str: String = row.get("level")?;
    let mechanic_str: Option<String> = row.get("mechanic")?;
    let primary_muscles_json: String = row.get("primary_muscles")?;
    let secondary_muscles_json: String = row.get("secondary_muscles")?;
    let instructions_json: String = row.get("instructions")?;
    let images_json: String = row.get("images")?;

    let category = serde_json::from_str(&format!("\"{category_str}\""))
        .unwrap_or(crate::model::Category::Strength);
    let level =
        serde_json::from_str(&format!("\"{level_str}\"")).unwrap_or(crate::model::Level::Beginner);
    let equipment = equipment_str.and_then(|s| serde_json::from_str(&format!("\"{s}\"")).ok());
    let force = force_str.and_then(|s| serde_json::from_str(&format!("\"{s}\"")).ok());
    let mechanic = mechanic_str.and_then(|s| serde_json::from_str(&format!("\"{s}\"")).ok());

    let primary_muscles = serde_json::from_str(&primary_muscles_json).unwrap_or_default();
    let secondary_muscles = serde_json::from_str(&secondary_muscles_json).unwrap_or_default();
    let instructions = serde_json::from_str(&instructions_json).unwrap_or_default();
    let images = serde_json::from_str(&images_json).unwrap_or_default();

    Ok(Exercise {
        id,
        name,
        force,
        level,
        mechanic,
        equipment,
        primary_muscles,
        secondary_muscles,
        instructions,
        category,
        images,
    })
}

// Serializes an enum to the same text the catalogue uses ("body only", "lower back"...)
pub(crate) fn enum_text<T: serde::Serialize>(value: &T) -> Result<String, rusqlite::Error> {
    serde_json::to_string(value)
        .map(|text| text.trim_matches('"').to_string())
        .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))
}

pub(crate) fn json_text<T: serde::Serialize>(value: &T) -> Result<String, rusqlite::Error> {
    serde_json::to_string(value).map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))
}

// Keeps only the non-empty lines, without surrounding spaces
fn clean_lines(lines: &[String]) -> Vec<String> {
    lines
        .iter()
        .map(|line| line.trim().to_string())
        .filter(|line| !line.is_empty())
        .collect()
}

// The id of a custom exercise comes from its name, so two with the same name cannot exist
pub(crate) fn custom_exercise_id(name: &str) -> String {
    format!("custom_{}", name.trim().to_lowercase().replace(' ', "_"))
}

pub fn create_custom_exercise(
    conn: &Connection,
    exercise: &NewExercise,
) -> Result<String, rusqlite::Error> {
    let id = custom_exercise_id(&exercise.name);
    // The exercise table only takes the three basic kinds (see its CHECK); the combined ones
    // are chosen per routine. The public functions refuse them before getting here.
    let log_type_text = exercise.log_type.as_str();

    conn.execute(
        "INSERT INTO exercise (
            id, name, category, equipment, force, level, mechanic,
            primary_muscles, secondary_muscles, instructions, images, log_type, is_custom
        ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, 1);",
        rusqlite::params![
            id,
            exercise.name.trim(),
            enum_text(&exercise.category)?,
            exercise.equipment.as_ref().map(enum_text).transpose()?,
            exercise.force.as_ref().map(enum_text).transpose()?,
            enum_text(&exercise.level)?,
            exercise.mechanic.as_ref().map(enum_text).transpose()?,
            json_text(&exercise.primary_muscles)?,
            json_text(&exercise.secondary_muscles)?,
            json_text(&clean_lines(&exercise.instructions))?,
            json_text(&clean_lines(&exercise.images))?,
            log_type_text,
        ],
    )?;

    Ok(id)
}

#[allow(clippy::too_many_arguments)]
pub fn query_exercises(
    conn: &Connection,
    query: &str,
    muscles: &[Muscle],
    equipment: &[Equipment],
    forces: &[Force],
    levels: &[Level],
    mechanics: &[Mechanic],
    categories: &[Category],
    language: &str,
) -> Result<Vec<Exercise>, rusqlite::Error> {
    let query = normalize(query);

    // Every exercise, with its name in the chosen language. The text of the search is
    // matched below, against the translated AND the English name, ignoring accents
    // (SQLite's own LIKE does not know accents).
    // The instructions are NOT read: they are the biggest text of an exercise, a list never
    // shows them, and each search would carry all 876 of them to Kotlin. `get_exercise`
    // gives the full text when one exercise is opened.
    let mut stmt = conn.prepare(
        "SELECT e.id, COALESCE(t.name, e.name) AS name, e.category, e.equipment, e.force,
                e.level, e.mechanic, e.primary_muscles, e.secondary_muscles,
                '[]' AS instructions,
                e.images, e.log_type, e.is_custom, e.name AS english_name
         FROM exercise e
         LEFT JOIN exercise_translation t ON t.exercise_id = e.id AND t.language = ?1
         ORDER BY COALESCE(t.name, e.name) COLLATE NOCASE ASC;",
    )?;

    let rows = stmt
        .query_map([language], |row| {
            Ok((row_to_exercise(row)?, row.get::<_, String>("english_name")?))
        })?
        .collect::<Result<Vec<_>, _>>()?;

    let filtered = rows
        .into_iter()
        .filter(|(ex, english_name)| {
            let name_ok =
                normalize(&ex.name).contains(&query) || normalize(english_name).contains(&query);
            name_ok
                && matches_filters(
                    ex, "", muscles, equipment, forces, levels, mechanics, categories,
                )
        })
        .map(|(ex, _)| ex)
        .collect();

    Ok(filtered)
}

// Lowercase and without accents, so "gemeos" finds "Gémeos" and "ABDOMINAIS" finds "abdominais"
fn normalize(text: &str) -> String {
    text.to_lowercase()
        .chars()
        .map(|c| match c {
            'á' | 'à' | 'â' | 'ã' | 'ä' => 'a',
            'é' | 'è' | 'ê' | 'ë' => 'e',
            'í' | 'ì' | 'î' | 'ï' => 'i',
            'ó' | 'ò' | 'ô' | 'õ' | 'ö' => 'o',
            'ú' | 'ù' | 'û' | 'ü' => 'u',
            'ç' => 'c',
            other => other,
        })
        .collect()
}

// Enum <-> text conversions. The text must match the CHECK constraints in 001_init.sql
fn sex_to_str(sex: Sex) -> &'static str {
    match sex {
        Sex::Male => "Male",
        Sex::Female => "Female",
    }
}

fn sex_from_str(text: &str) -> Option<Sex> {
    match text {
        "Male" => Some(Sex::Male),
        "Female" => Some(Sex::Female),
        _ => None,
    }
}

fn dumbbell_mode_to_str(mode: DumbbellWeightMode) -> &'static str {
    match mode {
        DumbbellWeightMode::PerDumbbell => "PerDumbbell",
        DumbbellWeightMode::Total => "Total",
    }
}

fn dumbbell_mode_from_str(text: &str) -> Option<DumbbellWeightMode> {
    match text {
        "PerDumbbell" => Some(DumbbellWeightMode::PerDumbbell),
        "Total" => Some(DumbbellWeightMode::Total),
        _ => None,
    }
}

// Inserts the profile (id = 1) or updates it if it already exists
pub fn save_profile(
    conn: &Connection,
    sex: Option<Sex>,
    birth_year: Option<u16>,
    height_cm: Option<u16>,
    dumbbell_weight_mode: DumbbellWeightMode,
    updated_at: i64,
) -> Result<(), rusqlite::Error> {
    conn.execute(
        "INSERT INTO user_profile (id, sex, birth_year, height_cm, dumbbell_weight_mode, updated_at)
         VALUES (1, ?1, ?2, ?3, ?4, ?5)
         ON CONFLICT(id) DO UPDATE SET
             sex = excluded.sex,
             birth_year = excluded.birth_year,
             height_cm = excluded.height_cm,
             dumbbell_weight_mode = excluded.dumbbell_weight_mode,
             updated_at = excluded.updated_at;",
        rusqlite::params![
            sex.map(sex_to_str),
            birth_year,
            height_cm,
            dumbbell_mode_to_str(dumbbell_weight_mode),
            updated_at
        ],
    )?;
    Ok(())
}

// Returns None when the profile was never saved
pub fn get_profile(conn: &Connection) -> Result<Option<UserProfile>, rusqlite::Error> {
    conn.query_row(
        "SELECT id, sex, birth_year, height_cm, dumbbell_weight_mode, updated_at
         FROM user_profile WHERE id = 1;",
        [],
        |row| {
            let sex_text: Option<String> = row.get("sex")?;
            let mode_text: String = row.get("dumbbell_weight_mode")?;
            let dumbbell_weight_mode = dumbbell_mode_from_str(&mode_text).ok_or_else(|| {
                rusqlite::Error::FromSqlConversionFailure(
                    4,
                    rusqlite::types::Type::Text,
                    format!("unknown dumbbell mode: {mode_text}").into(),
                )
            })?;

            Ok(UserProfile {
                id: row.get("id")?,
                sex: sex_text.as_deref().and_then(sex_from_str),
                birth_year: row.get("birth_year")?,
                height_cm: row.get("height_cm")?,
                dumbbell_weight_mode,
                updated_at: row.get("updated_at")?,
            })
        },
    )
    .optional()
}

// Appends a body weight measurement and returns its new id
pub fn add_body_weight(
    conn: &Connection,
    weight_grams: u32,
    measured_at: i64,
) -> Result<i64, rusqlite::Error> {
    conn.execute(
        "INSERT INTO body_weight_entry (weight_grams, measured_at) VALUES (?1, ?2);",
        rusqlite::params![weight_grams, measured_at],
    )?;
    Ok(conn.last_insert_rowid())
}

// Newest measurement first
pub fn list_body_weights(conn: &Connection) -> Result<Vec<BodyWeightEntry>, rusqlite::Error> {
    let mut stmt = conn.prepare(
        "SELECT id, weight_grams, measured_at
         FROM body_weight_entry
         ORDER BY measured_at DESC, id DESC;",
    )?;

    stmt.query_map([], |row| {
        Ok(BodyWeightEntry {
            id: row.get("id")?,
            weight_grams: row.get("weight_grams")?,
            measured_at: row.get("measured_at")?,
        })
    })?
    .collect()
}

// ---------- Workout lifecycle (3.7) ----------

fn set_type_to_str(set_type: SetType) -> &'static str {
    match set_type {
        SetType::WarmUp => "WarmUp",
        SetType::Normal => "Normal",
    }
}

fn set_type_from_str(text: &str) -> Option<SetType> {
    match text {
        "WarmUp" => Some(SetType::WarmUp),
        "Normal" => Some(SetType::Normal),
        _ => None,
    }
}

// Splits a SetValue into the three nullable columns (weight, reps, duration)
fn set_value_to_columns(value: &SetValue) -> (Option<u32>, Option<u32>, Option<u32>) {
    (value.weight_grams(), value.reps(), value.duration_seconds())
}

fn row_to_workout(row: &rusqlite::Row) -> Result<Workout, rusqlite::Error> {
    Ok(Workout {
        id: row.get("id")?,
        template_id: row.get("template_id")?,
        name: row.get("name")?,
        started_at: row.get("started_at")?,
        finished_at: row.get("finished_at")?,
        notes: row.get("notes")?,
    })
}

pub(crate) fn row_to_set_entry(row: &rusqlite::Row) -> Result<SetEntry, rusqlite::Error> {
    let set_type_text: String = row.get("set_type")?;
    let weight: Option<u32> = row.get("weight_grams")?;
    let reps: Option<u32> = row.get("reps")?;
    let duration: Option<u32> = row.get("duration_seconds")?;
    let reps_right: Option<u32> = row.get("reps_right")?;

    let bad_row = |message: String| {
        rusqlite::Error::FromSqlConversionFailure(0, rusqlite::types::Type::Text, message.into())
    };

    let set_type = set_type_from_str(&set_type_text)
        .ok_or_else(|| bad_row(format!("unknown set type: {set_type_text}")))?;

    // A set needs reps or a time; any weight, reps and time together is fine
    let value = SetValue::from_columns(weight, reps, duration)
        .ok_or_else(|| bad_row("invalid combination of set columns".to_string()))?;

    Ok(SetEntry {
        id: row.get("id")?,
        workout_exercise_id: row.get("workout_exercise_id")?,
        position: row.get("position")?,
        set_type,
        value,
        // Only a set with reps can have a right side
        reps_right: reps_right.filter(|_| reps.is_some()),
        logged_at: row.get("logged_at")?,
        confirmed: row.get("confirmed")?,
    })
}

pub fn start_workout(
    conn: &Connection,
    template_id: Option<i64>,
    name: &str,
    started_at: i64,
) -> Result<i64, rusqlite::Error> {
    conn.execute(
        "INSERT INTO workout (template_id, name, started_at) VALUES (?1, ?2, ?3);",
        rusqlite::params![template_id, name, started_at],
    )?;
    Ok(conn.last_insert_rowid())
}

// The active workout is the one that was not finished yet
pub fn get_active_workout(conn: &Connection) -> Result<Option<Workout>, rusqlite::Error> {
    conn.query_row(
        "SELECT id, template_id, name, started_at, finished_at, notes
         FROM workout WHERE finished_at IS NULL
         ORDER BY started_at DESC LIMIT 1;",
        [],
        row_to_workout,
    )
    .optional()
}

// How long after finishing a workout it can still be continued (finished by mistake)
pub const RESUME_WINDOW_SECONDS: i64 = 3600;

// A finished workout can be continued only while it is recent enough
pub fn can_resume(finished_at: i64, now: i64) -> bool {
    now - finished_at <= RESUME_WINDOW_SECONDS
}

// The workout that was finished last (the only one that can be continued), or None
fn latest_finished_workout(conn: &Connection) -> Result<Option<Workout>, rusqlite::Error> {
    conn.query_row(
        "SELECT id, template_id, name, started_at, finished_at, notes
         FROM workout WHERE finished_at IS NOT NULL
         ORDER BY finished_at DESC, id DESC LIMIT 1;",
        [],
        row_to_workout,
    )
    .optional()
}

// Opens a finished workout again. Returns how many rows changed (0 = not finished).
fn reopen_workout(conn: &Connection, workout_id: i64) -> Result<usize, rusqlite::Error> {
    conn.execute(
        "UPDATE workout SET finished_at = NULL WHERE id = ?1 AND finished_at IS NOT NULL;",
        [workout_id],
    )
}

// Returns how many rows changed (0 = unknown workout or already finished)
pub fn finish_workout(
    conn: &Connection,
    workout_id: i64,
    finished_at: i64,
) -> Result<usize, rusqlite::Error> {
    let tx = conn.unchecked_transaction()?;
    let changed = tx.execute(
        "UPDATE workout SET finished_at = ?1 WHERE id = ?2 AND finished_at IS NULL;",
        rusqlite::params![finished_at, workout_id],
    )?;
    if changed > 0 {
        // Sets that were copied but never confirmed did not happen: drop them
        tx.execute(
            "DELETE FROM set_entry
             WHERE confirmed = 0
               AND workout_exercise_id IN (
                   SELECT id FROM workout_exercise WHERE workout_id = ?1
               );",
            [workout_id],
        )?;
    }
    tx.commit()?;
    Ok(changed)
}

// The position is computed by SQL itself: last position + 1 (or 0 when empty)
pub fn add_workout_exercise(
    conn: &Connection,
    workout_id: i64,
    exercise_id: &str,
) -> Result<i64, rusqlite::Error> {
    conn.execute(
        "INSERT INTO workout_exercise (workout_id, exercise_id, position)
         SELECT ?1, ?2, COALESCE(MAX(position), -1) + 1
         FROM workout_exercise WHERE workout_id = ?1;",
        rusqlite::params![workout_id, exercise_id],
    )?;
    Ok(conn.last_insert_rowid())
}

pub fn list_workout_exercises(
    conn: &Connection,
    workout_id: i64,
) -> Result<Vec<WorkoutExercise>, rusqlite::Error> {
    let mut stmt = conn.prepare(
        "SELECT we.id, we.workout_id, we.exercise_id, we.position, we.notes, we.per_side,
                COALESCE(we.log_type, e.log_type) AS log_type
         FROM workout_exercise we JOIN exercise e ON e.id = we.exercise_id
         WHERE we.workout_id = ?1
         ORDER BY we.position ASC, we.id ASC;",
    )?;

    stmt.query_map([workout_id], |row| {
        let log_type_text: String = row.get("log_type")?;
        Ok(WorkoutExercise {
            log_type: parse_log_type(&log_type_text)?,
            id: row.get("id")?,
            workout_id: row.get("workout_id")?,
            exercise_id: row.get("exercise_id")?,
            position: row.get("position")?,
            notes: row.get("notes")?,
            per_side: row.get("per_side")?,
        })
    })?
    .collect()
}

// `reps_right`: the reps of the right side, for a set counted per side (then the reps of the
// value are the left side). None for a set counted together.
pub fn add_set(
    conn: &Connection,
    workout_exercise_id: i64,
    set_type: SetType,
    value: &SetValue,
    reps_right: Option<u32>,
    logged_at: i64,
) -> Result<i64, rusqlite::Error> {
    let (weight, reps, duration) = set_value_to_columns(value);
    conn.execute(
        "INSERT INTO set_entry (
             workout_exercise_id, position, set_type,
             weight_grams, reps, duration_seconds, reps_right, logged_at
         )
         SELECT ?1, COALESCE(MAX(position), -1) + 1, ?2, ?3, ?4, ?5, ?6, ?7
         FROM set_entry WHERE workout_exercise_id = ?1;",
        rusqlite::params![
            workout_exercise_id,
            set_type_to_str(set_type),
            weight,
            reps,
            duration,
            reps_right,
            logged_at
        ],
    )?;
    Ok(conn.last_insert_rowid())
}

// A set is valid when its value is, and a right side comes only with reps (more than 0) on
// the left side too
pub fn validate_set(value: &SetValue, reps_right: Option<u32>) -> bool {
    validate_set_value(value) && reps_right.is_none_or(|right| right > 0 && value.reps().is_some())
}

// Puts a deleted set back with the SAME position and time (used by "undo").
// It gets a new id, because the old row is gone.
pub fn restore_set(conn: &Connection, set: &SetEntry) -> Result<i64, rusqlite::Error> {
    let (weight, reps, duration) = set_value_to_columns(&set.value);
    conn.execute(
        "INSERT INTO set_entry (
             workout_exercise_id, position, set_type,
             weight_grams, reps, duration_seconds, reps_right, logged_at, confirmed
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9);",
        rusqlite::params![
            set.workout_exercise_id,
            set.position,
            set_type_to_str(set.set_type),
            weight,
            reps,
            duration,
            set.reps_right,
            set.logged_at,
            set.confirmed
        ],
    )?;
    Ok(conn.last_insert_rowid())
}

// Returns how many rows changed (0 = set not found)
pub fn update_set(
    conn: &Connection,
    set_id: i64,
    set_type: SetType,
    value: &SetValue,
    reps_right: Option<u32>,
) -> Result<usize, rusqlite::Error> {
    let (weight, reps, duration) = set_value_to_columns(value);
    conn.execute(
        "UPDATE set_entry
         SET set_type = ?1, weight_grams = ?2, reps = ?3, duration_seconds = ?4, reps_right = ?5
         WHERE id = ?6;",
        rusqlite::params![
            set_type_to_str(set_type),
            weight,
            reps,
            duration,
            reps_right,
            set_id
        ],
    )
}

// Returns how many rows changed (0 = set not found)
pub fn delete_set(conn: &Connection, set_id: i64) -> Result<usize, rusqlite::Error> {
    conn.execute("DELETE FROM set_entry WHERE id = ?1;", [set_id])
}

pub fn list_sets(
    conn: &Connection,
    workout_exercise_id: i64,
) -> Result<Vec<SetEntry>, rusqlite::Error> {
    let mut stmt = conn.prepare(
        "SELECT id, workout_exercise_id, position, set_type,
                weight_grams, reps, duration_seconds, reps_right, logged_at, confirmed
         FROM set_entry WHERE workout_exercise_id = ?1
         ORDER BY position ASC, id ASC;",
    )?;

    stmt.query_map([workout_exercise_id], row_to_set_entry)?
        .collect()
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum StoreError {
    #[error("storage error: {0}")]
    Db(#[from] rusqlite::Error),
    #[error("{0}")]
    Validation(String),
    #[error("internal lock error")]
    LockPoisoned,
}

// Deletes everything the user created and brings back the starter routines, so only the
// catalogue and the starters remain. The catalogue itself is not touched.
pub fn reset_user_data(conn: &mut Connection) -> Result<(), rusqlite::Error> {
    {
        let tx = conn.transaction()?;
        clear_user_data(&tx)?;
        // Go back to the version before the starters: they are created again below
        tx.execute_batch("PRAGMA user_version = 3;")?;
        tx.commit()?;
    }
    crate::starter::seed_starter_templates(conn)
}

// Deletes every row the user created. It does not commit: the caller owns the transaction,
// so the deletion and whatever comes next (reset or import) succeed or fail together.
pub(crate) fn clear_user_data(conn: &Connection) -> Result<(), rusqlite::Error> {
    // Children first: foreign keys are ON, and exercise rows are referenced by the others.
    // (set_entry would also go through ON DELETE CASCADE, but being explicit is clearer.)
    conn.execute_batch(
        "DELETE FROM set_entry;
         DELETE FROM workout_exercise;
         DELETE FROM workout;
         DELETE FROM template_exercise;
         DELETE FROM template;
         DELETE FROM exercise_progression;
         DELETE FROM body_weight_entry;
         DELETE FROM user_profile;
         DELETE FROM exercise WHERE is_custom = 1;
         -- AUTOINCREMENT counters, so new ids start from 1 again
         DELETE FROM sqlite_sequence;",
    )
}

#[derive(uniffi::Object)]
pub struct RiseStore {
    // pub(crate): other modules of this crate (templates.rs) use the same connection
    pub(crate) conn: Mutex<Connection>,
}

impl RiseStore {
    // Locks the connection for one operation (not exported to Kotlin)
    pub(crate) fn lock(&self) -> Result<std::sync::MutexGuard<'_, Connection>, StoreError> {
        self.conn.lock().map_err(|_| StoreError::LockPoisoned)
    }
}

#[uniffi::export]
impl RiseStore {
    // Constructor exposed to Kotlin as RiseStore.open(path)
    #[uniffi::constructor]
    pub fn open(path: String) -> Result<Self, StoreError> {
        let conn = open_path(path)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    // Returns one exercise by id (used to show names inside a workout)
    // `language` is "pt" or "en"
    pub fn get_exercise(&self, id: String, language: String) -> Result<Exercise, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(get_exercise(&conn, &id, &language)?)
    }

    // Tells which values a set of this exercise needs (weight + reps, reps only, or time)
    pub fn exercise_log_type(&self, id: String) -> Result<LogType, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(get_log_type(&conn, &id)?)
    }

    // Returns total number of exercises (catalogue + custom) in the database
    pub fn exercise_count(&self) -> Result<u32, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        let count = count_exercises(&conn)?;
        Ok(count)
    }

    // Searches unified exercises (catalogue + custom) directly in SQLite.
    // The results have an empty `instructions` list (see `query_exercises`).
    #[allow(clippy::too_many_arguments)]
    pub fn search_exercises(
        &self,
        query: String,
        muscles: Vec<Muscle>,
        equipment: Vec<Equipment>,
        forces: Vec<Force>,
        levels: Vec<Level>,
        mechanics: Vec<Mechanic>,
        categories: Vec<Category>,
        language: String,
    ) -> Result<Vec<Exercise>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        let matches = query_exercises(
            &conn,
            &query,
            &muscles,
            &equipment,
            &forces,
            &levels,
            &mechanics,
            &categories,
            &language,
        )?;
        Ok(matches)
    }

    // Creates a custom exercise in the database and returns its ID
    pub fn create_custom_exercise(&self, exercise: NewExercise) -> Result<String, StoreError> {
        if exercise.name.trim().is_empty() {
            return Err(StoreError::Validation(
                "exercise name cannot be empty".to_string(),
            ));
        }
        if !exercise.log_type.is_basic() {
            return Err(StoreError::Validation(
                "an exercise is logged by weight and reps, reps or time; other mixes are chosen in a routine"
                    .to_string(),
            ));
        }
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        match create_custom_exercise(&conn, &exercise) {
            Ok(id) => Ok(id),
            // The id comes from the name, so a repeated name breaks the PRIMARY KEY
            Err(rusqlite::Error::SqliteFailure(err, _))
                if err.code == rusqlite::ErrorCode::ConstraintViolation =>
            {
                Err(StoreError::Validation(
                    "an exercise with this name already exists".to_string(),
                ))
            }
            Err(other) => Err(other.into()),
        }
    }

    // Saves the single user profile; `updated_at` is epoch seconds (UTC)
    pub fn save_profile(
        &self,
        sex: Option<Sex>,
        birth_year: Option<u16>,
        height_cm: Option<u16>,
        dumbbell_weight_mode: DumbbellWeightMode,
        updated_at: i64,
    ) -> Result<(), StoreError> {
        // Approximate current year from epoch seconds (good enough for a sanity check)
        let current_year = (1970 + updated_at / 31_556_952) as u16;
        if let Some(year) = birth_year
            && !validate_birth_year(year, current_year)
        {
            return Err(StoreError::Validation("invalid birth year".to_string()));
        }
        if let Some(height) = height_cm
            && !validate_height_cm(height)
        {
            return Err(StoreError::Validation("invalid height".to_string()));
        }

        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        save_profile(
            &conn,
            sex,
            birth_year,
            height_cm,
            dumbbell_weight_mode,
            updated_at,
        )?;
        Ok(())
    }

    pub fn get_profile(&self) -> Result<Option<UserProfile>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(get_profile(&conn)?)
    }

    // Logs a body weight in grams (e.g. 72.5 kg = 72500); returns the entry id
    pub fn add_body_weight(&self, weight_grams: u32, measured_at: i64) -> Result<i64, StoreError> {
        if weight_grams == 0 {
            return Err(StoreError::Validation(
                "body weight must be greater than zero".to_string(),
            ));
        }
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(add_body_weight(&conn, weight_grams, measured_at)?)
    }

    pub fn list_body_weights(&self) -> Result<Vec<BodyWeightEntry>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(list_body_weights(&conn)?)
    }

    // Starts a workout; only one workout can be active at a time
    pub fn start_workout(
        &self,
        name: String,
        template_id: Option<i64>,
        started_at: i64,
    ) -> Result<i64, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        if get_active_workout(&conn)?.is_some() {
            return Err(StoreError::Validation(
                "there is already an active workout".to_string(),
            ));
        }
        Ok(start_workout(&conn, template_id, &name, started_at)?)
    }

    // Used on app start to resume an unfinished workout
    pub fn get_active_workout(&self) -> Result<Option<Workout>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(get_active_workout(&conn)?)
    }

    // The most recent finished workouts, newest first. A workout with no confirmed set is
    // left out: there is nothing to look at or to repeat.
    pub fn list_finished_workouts(&self, limit: u32) -> Result<Vec<Workout>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        let mut stmt = conn.prepare(
            "SELECT id, template_id, name, started_at, finished_at, notes
             FROM workout
             WHERE finished_at IS NOT NULL
               AND EXISTS (
                   SELECT 1 FROM set_entry s
                   JOIN workout_exercise we ON we.id = s.workout_exercise_id
                   WHERE we.workout_id = workout.id AND s.confirmed = 1
               )
             ORDER BY finished_at DESC, id DESC LIMIT ?1;",
        )?;
        let workouts = stmt
            .query_map([limit], row_to_workout)?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(workouts)
    }

    // One workout by id (finished or not), or None
    pub fn get_workout(&self, workout_id: i64) -> Result<Option<Workout>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(conn
            .query_row(
                "SELECT id, template_id, name, started_at, finished_at, notes
                 FROM workout WHERE id = ?1;",
                [workout_id],
                row_to_workout,
            )
            .optional()?)
    }

    pub fn finish_workout(&self, workout_id: i64, finished_at: i64) -> Result<(), StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        if finish_workout(&conn, workout_id, finished_at)? == 0 {
            return Err(StoreError::Validation(
                "workout not found or already finished".to_string(),
            ));
        }
        Ok(())
    }

    // The workout the user can still continue: the last one finished, less than an hour ago,
    // and only when no other workout is open. None otherwise.
    pub fn resumable_workout(&self, now: i64) -> Result<Option<Workout>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        if get_active_workout(&conn)?.is_some() {
            return Ok(None);
        }
        Ok(latest_finished_workout(&conn)?
            .filter(|w| w.finished_at.is_some_and(|at| can_resume(at, now))))
    }

    // Continues a workout that was finished by mistake. Only the last finished workout, within
    // the window, and only when there is no other open workout.
    pub fn resume_workout(&self, workout_id: i64, now: i64) -> Result<(), StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        if get_active_workout(&conn)?.is_some() {
            return Err(StoreError::Validation(
                "there is already an active workout".to_string(),
            ));
        }
        let allowed = latest_finished_workout(&conn)?.is_some_and(|w| {
            w.id == workout_id && w.finished_at.is_some_and(|at| can_resume(at, now))
        });
        if !allowed || reopen_workout(&conn, workout_id)? == 0 {
            return Err(StoreError::Validation(
                "this workout can no longer be continued".to_string(),
            ));
        }
        Ok(())
    }

    pub fn add_workout_exercise(
        &self,
        workout_id: i64,
        exercise_id: String,
    ) -> Result<i64, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(add_workout_exercise(&conn, workout_id, &exercise_id)?)
    }

    pub fn list_workout_exercises(
        &self,
        workout_id: i64,
    ) -> Result<Vec<WorkoutExercise>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(list_workout_exercises(&conn, workout_id)?)
    }

    // Saves one set immediately; returns the set id. `reps_right`: the right side of a set
    // counted per side (the reps of `value` are the left side), None otherwise.
    pub fn add_set(
        &self,
        workout_exercise_id: i64,
        set_type: SetType,
        value: SetValue,
        reps_right: Option<u32>,
        logged_at: i64,
    ) -> Result<i64, StoreError> {
        if !validate_set(&value, reps_right) {
            return Err(StoreError::Validation("invalid set values".to_string()));
        }
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(add_set(
            &conn,
            workout_exercise_id,
            set_type,
            &value,
            reps_right,
            logged_at,
        )?)
    }

    pub fn update_set(
        &self,
        set_id: i64,
        set_type: SetType,
        value: SetValue,
        reps_right: Option<u32>,
    ) -> Result<(), StoreError> {
        if !validate_set(&value, reps_right) {
            return Err(StoreError::Validation("invalid set values".to_string()));
        }
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        if update_set(&conn, set_id, set_type, &value, reps_right)? == 0 {
            return Err(StoreError::Validation("set not found".to_string()));
        }
        Ok(())
    }

    // Undo of delete_set: inserts the set again in its old position
    pub fn restore_set(&self, set: SetEntry) -> Result<i64, StoreError> {
        if !validate_set(&set.value, set.reps_right) {
            return Err(StoreError::Validation("invalid set values".to_string()));
        }
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(restore_set(&conn, &set)?)
    }

    pub fn delete_set(&self, set_id: i64) -> Result<(), StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        if delete_set(&conn, set_id)? == 0 {
            return Err(StoreError::Validation("set not found".to_string()));
        }
        Ok(())
    }

    pub fn list_sets(&self, workout_exercise_id: i64) -> Result<Vec<SetEntry>, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(list_sets(&conn, workout_exercise_id)?)
    }

    // The whole user data as a JSON text (see backup.rs). `exported_at` is Unix seconds.
    pub fn export_backup(&self, exported_at: i64) -> Result<String, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        crate::backup::export_json(&conn, exported_at)
    }

    // Replaces ALL user data with the content of a backup. The file is validated first and
    // nothing changes if it is not valid.
    pub fn import_backup(&self, json: String) -> Result<(), StoreError> {
        let mut conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        crate::backup::import_json(&mut conn, &json)
    }

    // Erases all user data (workouts, routines, profile, weights, custom exercises) and
    // recreates the starter routines
    pub fn reset_all_data(&self) -> Result<(), StoreError> {
        let mut conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        Ok(reset_user_data(&mut conn)?)
    }
}

#[cfg(test)]
impl RiseStore {
    // Opens an isolated in-memory store for unit tests
    pub fn open_in_memory() -> Result<Self, StoreError> {
        let conn = open_in_memory()?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn foreign_keys_are_enabled() {
        let conn = open_in_memory().expect("should open in-memory db");

        // Query the pragma value: returns an integer (1 = ON, 0 = OFF)
        let fk_enabled: i32 = conn
            .query_row("PRAGMA foreign_keys;", [], |row| row.get(0))
            .expect("should read pragma");

        assert_eq!(fk_enabled, 1);
    }

    #[test]
    fn migration_2_keeps_data_of_a_version_1_database() {
        // Build the database exactly as the app had it before phase 5
        let conn = Connection::open_in_memory().expect("should open");
        conn.execute_batch("PRAGMA foreign_keys = ON;")
            .expect("pragma");
        conn.execute_batch(MIGRATION_001).expect("migration 1");
        conn.execute(
            "INSERT INTO exercise (id, name, category, level, primary_muscles, secondary_muscles,
                                   instructions, images, log_type, is_custom)
             VALUES ('x', 'X', 'strength', 'beginner', '[]', '[]', '[]', '[]', 'RepsOnly', 1);",
            [],
        )
        .expect("exercise");
        conn.execute(
            "INSERT INTO workout (name, started_at) VALUES ('old', 1);",
            [],
        )
        .expect("workout");
        conn.execute(
            "INSERT INTO workout_exercise (workout_id, exercise_id, position) VALUES (1, 'x', 0);",
            [],
        )
        .expect("workout exercise");
        conn.execute(
            "INSERT INTO set_entry (workout_exercise_id, position, set_type, reps, logged_at)
             VALUES (1, 0, 'Normal', 10, 1);",
            [],
        )
        .expect("set");
        conn.execute(
            "INSERT INTO template (name, created_at) VALUES ('old', 1);",
            [],
        )
        .expect("template");

        migrate(&conn).expect("should migrate up");

        let version: u32 = conn
            .query_row("PRAGMA user_version;", [], |row| row.get(0))
            .expect("version");
        // migrate() stops at 3: version 4 is the starter routines, created when opening
        assert_eq!(version, 3);
        // Old rows survive, with the defaults of the new columns
        let confirmed: bool = conn
            .query_row("SELECT confirmed FROM set_entry;", [], |row| row.get(0))
            .expect("set survives");
        assert!(confirmed, "old sets count as confirmed");
        let favorite: bool = conn
            .query_row("SELECT is_favorite FROM template;", [], |row| row.get(0))
            .expect("template survives");
        assert!(!favorite);
    }

    // Someone who used 1.2.0 updates to 1.3.0: the database has every migration up to 005, the
    // starter routines (version 4), routines with the old 90 s rest, finished workouts and one
    // running. Opening it must keep everything and only add the new columns.
    #[test]
    fn a_database_of_version_1_2_0_opens_with_all_its_data() {
        let path = std::env::temp_dir().join(format!("rise_upgrade_{}.db", std::process::id()));
        let path_text = path.to_string_lossy().to_string();
        let _ = std::fs::remove_file(&path);

        {
            // The database exactly as 1.2.0 builds it (no 006)
            let conn = Connection::open(&path).expect("open");
            conn.execute_batch("PRAGMA foreign_keys = ON;")
                .expect("pragma");
            conn.execute_batch(MIGRATION_001).expect("001");
            conn.execute_batch(MIGRATION_002).expect("002");
            conn.execute_batch(MIGRATION_003).expect("003");
            conn.execute_batch(MIGRATION_004).expect("004");
            conn.execute_batch(MIGRATION_005).expect("005");
            conn.execute_batch(
                "PRAGMA user_version = 4;
                 INSERT INTO exercise (id, name, category, level, primary_muscles,
                                       secondary_muscles, instructions, images, log_type)
                 VALUES ('Barbell_Deadlift', 'Barbell Deadlift', 'strength', 'beginner',
                         '[\"lower back\"]', '[]', '[]', '[]', 'WeightReps'),
                        ('Plank', 'Plank', 'strength', 'beginner',
                         '[\"abdominals\"]', '[]', '[]', '[]', 'Time');
                 INSERT INTO template (id, name, created_at) VALUES (1, 'Mine', 1);
                 INSERT INTO template_exercise
                     (template_id, exercise_id, position, target_sets, rest_seconds, target_value)
                 VALUES (1, 'Barbell_Deadlift', 0, 3, 90, 5),
                        (1, 'Plank', 1, 3, 120, 45);
                 INSERT INTO workout (id, template_id, name, started_at, finished_at)
                 VALUES (1, 1, 'Mine', 100, 200);
                 INSERT INTO workout_exercise (id, workout_id, exercise_id, position)
                 VALUES (1, 1, 'Barbell_Deadlift', 0), (2, 1, 'Plank', 1);
                 INSERT INTO set_entry (workout_exercise_id, position, set_type, weight_grams,
                                        reps, duration_seconds, logged_at)
                 VALUES (1, 0, 'Normal', 100000, 5, NULL, 150),
                        (2, 0, 'Normal', NULL, NULL, 45, 160);
                 INSERT INTO workout (id, template_id, name, started_at) VALUES (2, 1, 'Mine', 300);
                 INSERT INTO workout_exercise (id, workout_id, exercise_id, position)
                 VALUES (3, 2, 'Barbell_Deadlift', 0);",
            )
            .expect("1.2.0 data");
        }

        let store = RiseStore::open(path_text.clone()).expect("1.3.0 opens it");

        // Routines: the rest that was the old default follows the settings now; a rest the user
        // chose stays. Each exercise is logged its own way, as before.
        let items = store.list_template_exercises(1).expect("items");
        assert_eq!(items.len(), 2);
        assert_eq!(items[0].rest_seconds, None);
        assert_eq!(items[1].rest_seconds, Some(120));
        assert_eq!(items[0].log_type, LogType::WeightReps);
        assert_eq!(items[1].log_type, LogType::Time);
        assert_eq!(
            (items[0].target_value, items[1].target_value),
            (Some(5), Some(45))
        );
        let template = store.get_template(1).expect("read").expect("template");
        assert_eq!(template.rest_seconds, None);

        // The finished workout and its sets, the records and "last time"
        let done = store.list_workout_exercises(1).expect("exercises");
        assert_eq!(done[0].log_type, LogType::WeightReps);
        assert_eq!(done[1].log_type, LogType::Time);
        assert_eq!(
            store.list_sets(1).expect("sets")[0].value,
            SetValue::WeightReps {
                weight_grams: 100_000,
                reps: 5
            }
        );
        assert_eq!(
            store.list_sets(2).expect("sets")[0].value,
            SetValue::Time {
                duration_seconds: 45
            }
        );
        assert_eq!(
            store
                .last_performance("Barbell_Deadlift".to_string(), false)
                .expect("last")
                .sets
                .len(),
            1
        );
        assert!(
            store
                .exercise_progress("Barbell_Deadlift".to_string(), false)
                .expect("progress")
                .records
                .heaviest
                .is_some()
        );

        // The workout that was running goes on: sets can be added and the order changed
        let active = store.get_active_workout().expect("read").expect("active");
        assert_eq!(active.id, 2);
        store
            .add_set(
                3,
                SetType::Normal,
                SetValue::WeightReps {
                    weight_grams: 105_000,
                    reps: 5,
                },
                None,
                310,
            )
            .expect("set in the running workout");
        store
            .add_workout_exercise(2, "Plank".to_string())
            .expect("add");
        let second = store.list_workout_exercises(2).expect("list")[1].id;
        store.move_workout_exercise(second, true).expect("move");
        assert_eq!(
            store.list_workout_exercises(2).expect("list")[0].exercise_id,
            "Plank"
        );

        // A backup made now goes back in, and opening the database again changes nothing
        let backup = store.export_backup(400).expect("export");
        store.import_backup(backup).expect("import");
        assert_eq!(store.list_template_exercises(1).expect("items").len(), 2);
        drop(store);
        let again = RiseStore::open(path_text).expect("reopen");
        assert_eq!(
            again.list_template_exercises(1).expect("items")[1].rest_seconds,
            Some(120)
        );
        drop(again);
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn a_database_of_version_1_3_0_opens_with_all_its_data() {
        let path = std::env::temp_dir().join(format!("rise_upgrade_13_{}.db", std::process::id()));
        let path_text = path.to_string_lossy().to_string();
        let _ = std::fs::remove_file(&path);

        {
            // The database exactly as 1.3.0 builds it (no 007)
            let conn = Connection::open(&path).expect("open");
            conn.execute_batch("PRAGMA foreign_keys = ON;")
                .expect("pragma");
            for migration in [
                MIGRATION_001,
                MIGRATION_002,
                MIGRATION_003,
                MIGRATION_004,
                MIGRATION_005,
                MIGRATION_006,
            ] {
                conn.execute_batch(migration).expect("migration");
            }
            conn.execute_batch(
                "PRAGMA user_version = 4;
                 INSERT INTO exercise (id, name, category, level, primary_muscles,
                                       secondary_muscles, instructions, images, log_type)
                 VALUES ('Standing_Calf_Raises', 'Standing Calf Raises', 'strength', 'beginner',
                         '[\"calves\"]', '[]', '[]', '[]', 'WeightReps');
                 INSERT INTO template (id, name, created_at, rest_seconds) VALUES (1, 'Legs', 1, 60);
                 INSERT INTO template_exercise
                     (template_id, exercise_id, position, target_sets, target_value, log_type)
                 VALUES (1, 'Standing_Calf_Raises', 0, 3, 15, 'RepsOnly');
                 INSERT INTO workout (id, template_id, name, started_at, finished_at)
                 VALUES (1, 1, 'Legs', 100, 200);
                 INSERT INTO workout_exercise (id, workout_id, exercise_id, position, log_type)
                 VALUES (1, 1, 'Standing_Calf_Raises', 0, 'RepsOnly');
                 INSERT INTO set_entry (workout_exercise_id, position, set_type, reps, logged_at)
                 VALUES (1, 0, 'Normal', 30, 150);",
            )
            .expect("1.3.0 data");
        }

        let store = RiseStore::open(path_text.clone()).expect("1.4.0 opens it");

        // Nothing is counted per side until the user chooses it; the old set is unchanged
        let items = store.list_template_exercises(1).expect("items");
        assert_eq!(items[0].log_type, LogType::RepsOnly);
        assert!(!items[0].per_side);
        assert!(!store.list_workout_exercises(1).expect("list")[0].per_side);
        let old = &store.list_sets(1).expect("sets")[0];
        assert_eq!(old.value, SetValue::RepsOnly { reps: 30 });
        assert_eq!(old.reps_right, None);

        // Choosing it in the routine reaches the next workout, which logs both sides
        store
            .set_template_exercise_per_side(items[0].id, true)
            .expect("per side");
        let workout = store.start_workout_from_template(1, 300).expect("start");
        let entry = &store.list_workout_exercises(workout).expect("list")[0];
        assert!(entry.per_side);
        store
            .add_set(
                entry.id,
                SetType::Normal,
                SetValue::RepsOnly { reps: 15 },
                Some(14),
                310,
            )
            .expect("set per side");
        assert_eq!(
            store.list_sets(entry.id).expect("sets")[0].reps_right,
            Some(14)
        );

        // A backup keeps the sides, and opening again does not run 007 twice
        let backup = store.export_backup(400).expect("export");
        store.import_backup(backup).expect("import");
        drop(store);
        let again = RiseStore::open(path_text).expect("reopen");
        assert!(again.list_template_exercises(1).expect("items")[0].per_side);
        assert_eq!(
            again.list_sets(entry.id).expect("sets")[0].reps_right,
            Some(14)
        );
        drop(again);
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn reset_keeps_only_the_catalogue_and_the_starter_routines() {
        let mut conn = open_in_memory().expect("should open db");
        let catalogue = count_exercises(&conn).expect("count");
        let starters: u32 = conn
            .query_row("SELECT COUNT(*) FROM template;", [], |row| row.get(0))
            .expect("starters");

        // User data of every kind
        create_custom_exercise(
            &conn,
            &NewExercise::simple("My Curl", LogType::WeightReps, vec![Muscle::Biceps]),
        )
        .expect("custom exercise");
        conn.execute_batch(
            "INSERT INTO template (name, created_at) VALUES ('Mine', 1);
             INSERT INTO workout (name, started_at) VALUES ('w', 1);
             INSERT INTO workout_exercise (workout_id, exercise_id, position)
                 VALUES (1, 'Superman', 0);
             INSERT INTO set_entry (workout_exercise_id, position, set_type, reps, logged_at)
                 VALUES (1, 0, 'Normal', 10, 1);
             INSERT INTO body_weight_entry (weight_grams, measured_at) VALUES (70000, 1);
             INSERT INTO user_profile (id, updated_at) VALUES (1, 1);",
        )
        .expect("user data");

        reset_user_data(&mut conn).expect("reset");

        let count = |table: &str| -> u32 {
            conn.query_row(&format!("SELECT COUNT(*) FROM {table};"), [], |row| {
                row.get(0)
            })
            .expect("count")
        };
        assert_eq!(count("set_entry"), 0);
        assert_eq!(count("workout_exercise"), 0);
        assert_eq!(count("workout"), 0);
        assert_eq!(count("body_weight_entry"), 0);
        assert_eq!(count("user_profile"), 0);
        // Only the starters are left, and the catalogue is intact (custom exercise is gone)
        assert_eq!(count("template"), starters);
        assert_eq!(count_exercises(&conn).expect("count"), catalogue);
        let version: u32 = conn
            .query_row("PRAGMA user_version;", [], |row| row.get(0))
            .expect("version");
        assert_eq!(version, 4);
    }

    #[test]
    fn migration_applies_and_is_idempotent() {
        let conn = open_in_memory().expect("should open db");

        // Opening runs every migration and creates the starter routines: version 4
        let version: u32 = conn
            .query_row("PRAGMA user_version;", [], |row| row.get(0))
            .expect("should read version");
        assert_eq!(version, 4);

        // Running migrate a second time must not fail (idempotence)
        assert!(migrate(&conn).is_ok());

        let version_after: u32 = conn
            .query_row("PRAGMA user_version;", [], |row| row.get(0))
            .expect("should read version");
        assert_eq!(version_after, 4);
    }

    #[test]
    fn seeds_catalogue_and_inserts_custom_exercise() {
        let conn = open_in_memory().expect("should open db");

        let initial_count = count_exercises(&conn).expect("should count");
        assert!(
            initial_count >= 800,
            "expected at least 800 catalogue exercises, got {initial_count}"
        );

        let custom_id = create_custom_exercise(
            &conn,
            &NewExercise::simple("My Special Curl", LogType::WeightReps, vec![Muscle::Biceps]),
        )
        .expect("should insert custom exercise");

        assert!(custom_id.starts_with("custom_"));
        let new_count = count_exercises(&conn).expect("should count");
        assert_eq!(new_count, initial_count + 1);
    }

    // A file in the temp folder, deleted at the end of the test
    struct TempDb(std::path::PathBuf);

    impl TempDb {
        fn new(name: &str) -> Self {
            let path = std::env::temp_dir().join(format!("rise_test_{name}.db"));
            let _ = std::fs::remove_file(&path);
            TempDb(path)
        }
    }

    impl Drop for TempDb {
        fn drop(&mut self) {
            let _ = std::fs::remove_file(&self.0);
        }
    }

    #[test]
    fn a_database_from_before_the_routine_order_keeps_its_alphabetical_order() {
        let file = TempDb::new("template_order");
        drop(open_path(&file.0).expect("first open"));

        // Go back to how the database looked before: no column, no trigger, own routines
        let conn = Connection::open(&file.0).expect("plain connection");
        conn.execute_batch(
            "DROP TRIGGER template_sort_order_on_insert;
             ALTER TABLE template DROP COLUMN sort_order;
             DELETE FROM template;
             INSERT INTO template (name, created_at) VALUES ('banana', 1), ('Apple', 2), ('cherry', 3);",
        )
        .expect("old shape");
        drop(conn);

        let store = RiseStore::open(file.0.to_string_lossy().into_owned()).expect("reopen");
        let names: Vec<String> = store
            .list_templates()
            .expect("list")
            .into_iter()
            .map(|t| t.name)
            .collect();
        assert_eq!(names, vec!["Apple", "banana", "cherry"]);

        // And opening again does not try to add the column a second time
        drop(store);
        open_path(&file.0).expect("third open");
    }

    #[test]
    fn reopening_does_not_copy_the_bundled_data_again() {
        let file = TempDb::new("skip_seed");
        drop(open_path(&file.0).expect("first open"));

        // Damage a catalogue row on purpose. If the next open copied the data again, it would
        // be repaired (INSERT OR REPLACE for the translation).
        let conn = Connection::open(&file.0).expect("plain connection");
        conn.execute(
            "UPDATE exercise_translation SET name = 'changed' WHERE exercise_id = '3_4_Sit-Up';",
            [],
        )
        .expect("update");
        drop(conn);

        let conn = open_path(&file.0).expect("second open");
        let name: String = conn
            .query_row(
                "SELECT name FROM exercise_translation WHERE exercise_id = '3_4_Sit-Up';",
                [],
                |row| row.get(0),
            )
            .expect("read");
        assert_eq!(name, "changed", "the second open must not rewrite the data");
    }

    #[test]
    fn a_different_bundled_file_is_copied_again() {
        let file = TempDb::new("reseed");
        drop(open_path(&file.0).expect("first open"));

        // Pretend the last copy came from another version of the files
        let conn = Connection::open(&file.0).expect("plain connection");
        conn.execute(
            "UPDATE exercise_translation SET name = 'changed' WHERE exercise_id = '3_4_Sit-Up';",
            [],
        )
        .expect("update");
        conn.execute("UPDATE app_meta SET value = 'old';", [])
            .expect("meta");
        drop(conn);

        let conn = open_path(&file.0).expect("second open");
        let name: String = conn
            .query_row(
                "SELECT name FROM exercise_translation WHERE exercise_id = '3_4_Sit-Up';",
                [],
                |row| row.get(0),
            )
            .expect("read");
        assert_eq!(name, "Abdominal 3/4", "new files must reach the database");
        let saved: String = conn
            .query_row("SELECT value FROM app_meta;", [], |row| row.get(0))
            .expect("meta");
        assert_eq!(saved, bundled_data_fingerprint());
    }

    #[test]
    fn an_old_database_without_the_fingerprint_is_filled_once() {
        // A database from before the fingerprint existed has the data but no app_meta row
        let file = TempDb::new("legacy");
        drop(open_path(&file.0).expect("first open"));
        let conn = Connection::open(&file.0).expect("plain connection");
        conn.execute("DROP TABLE app_meta;", []).expect("drop");
        drop(conn);

        let conn = open_path(&file.0).expect("open again");
        let rows: u32 = conn
            .query_row("SELECT COUNT(*) FROM app_meta;", [], |row| row.get(0))
            .expect("count");
        assert_eq!(rows, 1);
        assert!(count_exercises(&conn).expect("count") >= 800);
    }

    #[test]
    fn search_results_leave_out_the_instructions_but_get_exercise_has_them() {
        let store = RiseStore::open_in_memory().expect("open");
        let results = store
            .search_exercises(
                String::new(),
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                "en".to_string(),
            )
            .expect("search");
        assert!(results.len() >= 800);
        assert!(results.iter().all(|e| e.instructions.is_empty()));

        let full = store
            .get_exercise("3_4_Sit-Up".to_string(), "en".to_string())
            .expect("get");
        assert!(!full.instructions.is_empty());
    }

    #[test]
    fn profile_is_none_then_saved_then_updated_in_place() {
        let conn = open_in_memory().expect("should open db");
        assert_eq!(get_profile(&conn).expect("should read"), None);

        save_profile(
            &conn,
            Some(Sex::Male),
            Some(1995),
            Some(180),
            DumbbellWeightMode::Total,
            1_000,
        )
        .expect("should save");
        let saved = get_profile(&conn)
            .expect("should read")
            .expect("should exist");
        assert_eq!(saved.id, 1);
        assert_eq!(saved.sex, Some(Sex::Male));
        assert_eq!(saved.birth_year, Some(1995));
        assert_eq!(saved.dumbbell_weight_mode, DumbbellWeightMode::Total);

        // Saving again must update the same row, with optional fields cleared
        save_profile(
            &conn,
            None,
            None,
            None,
            DumbbellWeightMode::PerDumbbell,
            2_000,
        )
        .expect("should update");
        let updated = get_profile(&conn)
            .expect("should read")
            .expect("should exist");
        assert_eq!(updated.sex, None);
        assert_eq!(updated.height_cm, None);
        assert_eq!(updated.updated_at, 2_000);

        let rows: u32 = conn
            .query_row("SELECT COUNT(*) FROM user_profile;", [], |row| row.get(0))
            .expect("should count");
        assert_eq!(rows, 1);
    }

    #[test]
    fn body_weights_are_listed_newest_first() {
        let conn = open_in_memory().expect("should open db");
        add_body_weight(&conn, 72_500, 100).expect("should add");
        add_body_weight(&conn, 73_000, 300).expect("should add");
        add_body_weight(&conn, 72_800, 200).expect("should add");

        let list = list_body_weights(&conn).expect("should list");
        let weights: Vec<u32> = list.iter().map(|e| e.weight_grams).collect();
        assert_eq!(weights, vec![73_000, 72_800, 72_500]);
    }

    #[test]
    fn store_validates_profile_and_body_weight() {
        let store = RiseStore::open_in_memory().expect("should open store");
        let now = 1_800_000_000; // around 2027

        let bad_height =
            store.save_profile(None, None, Some(30), DumbbellWeightMode::PerDumbbell, now);
        assert!(matches!(bad_height, Err(StoreError::Validation(_))));

        let bad_year =
            store.save_profile(None, Some(1800), None, DumbbellWeightMode::PerDumbbell, now);
        assert!(matches!(bad_year, Err(StoreError::Validation(_))));

        assert!(matches!(
            store.add_body_weight(0, now),
            Err(StoreError::Validation(_))
        ));

        store
            .save_profile(
                Some(Sex::Female),
                Some(2000),
                Some(165),
                DumbbellWeightMode::Total,
                now,
            )
            .expect("valid profile should save");
        assert!(store.get_profile().expect("should read").is_some());
    }

    #[test]
    fn full_workout_cycle_in_memory() {
        let conn = open_in_memory().expect("should open db");
        assert_eq!(get_active_workout(&conn).expect("should read"), None);

        let workout_id = start_workout(&conn, None, "Push day", 1_000).expect("should start");
        let active = get_active_workout(&conn)
            .expect("should read")
            .expect("should be active");
        assert_eq!(active.id, workout_id);
        assert_eq!(active.finished_at, None);

        // Exercises keep their order
        let curl = create_custom_exercise(
            &conn,
            &NewExercise::simple("Test Curl", LogType::WeightReps, vec![Muscle::Biceps]),
        )
        .expect("should create");
        let plank = create_custom_exercise(
            &conn,
            &NewExercise::simple("Test Plank", LogType::Time, vec![Muscle::Abdominals]),
        )
        .expect("should create");
        let we_curl = add_workout_exercise(&conn, workout_id, &curl).expect("should add");
        let we_plank = add_workout_exercise(&conn, workout_id, &plank).expect("should add");
        let exercises = list_workout_exercises(&conn, workout_id).expect("should list");
        assert_eq!(exercises.len(), 2);
        assert_eq!((exercises[0].id, exercises[0].position), (we_curl, 0));
        assert_eq!((exercises[1].id, exercises[1].position), (we_plank, 1));

        // Sets: add, edit, delete
        let value = SetValue::WeightReps {
            weight_grams: 20_000,
            reps: 10,
        };
        let set_a =
            add_set(&conn, we_curl, SetType::WarmUp, &value, None, 1_010).expect("should add");
        let set_b =
            add_set(&conn, we_curl, SetType::Normal, &value, None, 1_020).expect("should add");
        let sets = list_sets(&conn, we_curl).expect("should list");
        assert_eq!(sets.len(), 2);
        assert_eq!(sets[0].set_type, SetType::WarmUp);
        assert_eq!(sets[1].position, 1);

        let edited = SetValue::WeightReps {
            weight_grams: 22_500,
            reps: 8,
        };
        assert_eq!(
            update_set(&conn, set_b, SetType::Normal, &edited, None).expect("should update"),
            1
        );
        let sets = list_sets(&conn, we_curl).expect("should list");
        assert_eq!(sets[1].value, edited);

        assert_eq!(delete_set(&conn, set_a).expect("should delete"), 1);
        assert_eq!(list_sets(&conn, we_curl).expect("should list").len(), 1);
        assert_eq!(delete_set(&conn, set_a).expect("should not fail"), 0);

        // Undo: a deleted set comes back in the same place, with the same values
        let before = list_sets(&conn, we_curl).expect("should list");
        let deleted = before[0].clone();
        delete_set(&conn, deleted.id).expect("should delete");
        let new_id = restore_set(&conn, &deleted).expect("should restore");
        let after = list_sets(&conn, we_curl).expect("should list");
        assert_eq!(after.len(), before.len());
        assert_ne!(new_id, deleted.id);
        assert_eq!(after[0].position, deleted.position);
        assert_eq!(after[0].value, deleted.value);
        assert_eq!(after[0].logged_at, deleted.logged_at);

        // The other kinds of set round-trip too
        let hold = SetValue::Time {
            duration_seconds: 60,
        };
        add_set(&conn, we_plank, SetType::Normal, &hold, None, 1_030).expect("should add");
        assert_eq!(
            list_sets(&conn, we_plank).expect("should list")[0].value,
            hold
        );

        // Finishing removes it from "active"
        assert_eq!(
            finish_workout(&conn, workout_id, 2_000).expect("should finish"),
            1
        );
        assert_eq!(get_active_workout(&conn).expect("should read"), None);
        assert_eq!(
            finish_workout(&conn, workout_id, 3_000).expect("should not fail"),
            0
        );
    }

    #[test]
    fn store_enforces_workout_rules() {
        let store = RiseStore::open_in_memory().expect("should open store");
        let workout_id = store
            .start_workout("Legs".to_string(), None, 1_000)
            .expect("should start");

        // Only one active workout at a time
        assert!(matches!(
            store.start_workout("Another".to_string(), None, 1_001),
            Err(StoreError::Validation(_))
        ));

        // Unknown exercise is rejected by the foreign key
        assert!(
            store
                .add_workout_exercise(workout_id, "does_not_exist".to_string())
                .is_err()
        );

        let exercise_id = store
            .create_custom_exercise(NewExercise::simple(
                "Test Squat",
                LogType::WeightReps,
                vec![],
            ))
            .expect("should create");
        // The exercise can be read back by id
        let loaded = store
            .get_exercise(exercise_id.clone(), "en".to_string())
            .expect("should find");
        assert_eq!(loaded.name, "Test Squat");
        assert_eq!(
            store
                .exercise_log_type(exercise_id.clone())
                .expect("should read"),
            LogType::WeightReps
        );
        // A catalogue exercise has its log type computed by the rules
        assert_eq!(
            store
                .exercise_log_type("Barbell_Deadlift".to_string())
                .expect("should read"),
            LogType::WeightReps
        );
        assert!(
            store
                .get_exercise("nope".to_string(), "en".to_string())
                .is_err()
        );

        let we = store
            .add_workout_exercise(workout_id, exercise_id)
            .expect("should add");

        // Invalid set (reps = 0) is rejected before touching the database
        let bad = SetValue::WeightReps {
            weight_grams: 100_000,
            reps: 0,
        };
        assert!(matches!(
            store.add_set(we, SetType::Normal, bad, None, 1_010),
            Err(StoreError::Validation(_))
        ));

        let good = SetValue::WeightReps {
            weight_grams: 100_000,
            reps: 5,
        };
        let set_id = store
            .add_set(we, SetType::Normal, good, None, 1_010)
            .expect("should add set");
        store.delete_set(set_id).expect("should delete");
        assert!(matches!(
            store.delete_set(set_id),
            Err(StoreError::Validation(_))
        ));

        store
            .finish_workout(workout_id, 2_000)
            .expect("should finish");
        assert!(store.get_active_workout().expect("should read").is_none());
    }

    #[test]
    fn data_survives_closing_and_reopening_the_store() {
        // Unique file in the system temp folder so parallel test runs don't collide
        let path = std::env::temp_dir().join(format!("rise_reopen_{}.db", std::process::id()));
        let path_text = path.to_string_lossy().to_string();
        let _ = std::fs::remove_file(&path);

        let (workout_id, we_id) = {
            let store = RiseStore::open(path_text.clone()).expect("should open");
            let workout_id = store
                .start_workout("Reopen test".to_string(), None, 1_000)
                .expect("should start");
            let exercise_id = store
                .create_custom_exercise(NewExercise::simple(
                    "Reopen Curl",
                    LogType::WeightReps,
                    vec![],
                ))
                .expect("should create");
            let we_id = store
                .add_workout_exercise(workout_id, exercise_id)
                .expect("should add");
            let value = SetValue::WeightReps {
                weight_grams: 20_000,
                reps: 10,
            };
            store
                .add_set(we_id, SetType::Normal, value, None, 1_010)
                .expect("should add set");
            (workout_id, we_id)
            // `store` is dropped here: the connection is closed
        };

        let reopened = RiseStore::open(path_text).expect("should reopen");
        let active = reopened
            .get_active_workout()
            .expect("should read")
            .expect("workout should still be active");
        assert_eq!(active.id, workout_id);
        let sets = reopened.list_sets(we_id).expect("should list");
        assert_eq!(sets.len(), 1);
        assert_eq!(
            sets[0].value,
            SetValue::WeightReps {
                weight_grams: 20_000,
                reps: 10
            }
        );

        drop(reopened);
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn custom_exercise_keeps_every_field() {
        let store = RiseStore::open_in_memory().expect("should open store");
        let id = store
            .create_custom_exercise(NewExercise {
                name: "  Zzyzx Squat  ".to_string(),
                category: Category::Powerlifting,
                equipment: Some(Equipment::Barbell),
                force: Some(Force::Push),
                level: Level::Expert,
                mechanic: Some(Mechanic::Compound),
                primary_muscles: vec![Muscle::Quadriceps],
                secondary_muscles: vec![Muscle::LowerBack, Muscle::Glutes],
                // Blank lines and extra spaces are dropped
                instructions: vec![
                    " Hold the bar in the elbows ".to_string(),
                    "".to_string(),
                    "Squat down".to_string(),
                ],
                images: vec!["exercise_images/a.jpg".to_string()],
                log_type: LogType::WeightReps,
            })
            .expect("should create");

        let results = store
            .search_exercises(
                "zzyzx".to_string(),
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                "en".to_string(),
            )
            .expect("should search");
        assert_eq!(results.len(), 1);
        let ex = &results[0];
        assert_eq!(ex.id, id);
        assert_eq!(ex.name, "Zzyzx Squat");
        assert_eq!(ex.category, Category::Powerlifting);
        assert_eq!(ex.equipment, Some(Equipment::Barbell));
        assert_eq!(ex.force, Some(Force::Push));
        assert_eq!(ex.level, Level::Expert);
        assert_eq!(ex.mechanic, Some(Mechanic::Compound));
        assert_eq!(ex.primary_muscles, vec![Muscle::Quadriceps]);
        assert_eq!(
            ex.secondary_muscles,
            vec![Muscle::LowerBack, Muscle::Glutes]
        );
        assert_eq!(ex.images, vec!["exercise_images/a.jpg"]);

        // A search leaves the instructions out; opening the exercise has them (cleaned up)
        assert!(ex.instructions.is_empty());
        let full = store
            .get_exercise(id, "en".to_string())
            .expect("should get");
        assert_eq!(
            full.instructions,
            vec!["Hold the bar in the elbows", "Squat down"]
        );
    }

    #[test]
    fn rise_store_counts_exercises() {
        let store = RiseStore::open_in_memory().expect("should open in-memory store");
        let count = store.exercise_count().expect("should count exercises");
        assert!(count >= 800, "expected at least 800 exercises, got {count}");
    }

    #[test]
    fn can_resume_only_inside_the_window() {
        assert!(can_resume(1_000, 1_000));
        assert!(can_resume(1_000, 1_000 + RESUME_WINDOW_SECONDS));
        assert!(!can_resume(1_000, 1_000 + RESUME_WINDOW_SECONDS + 1));
    }

    #[test]
    fn a_workout_finished_by_mistake_can_be_continued() {
        let store = RiseStore::open_in_memory().expect("should open store");
        let id = store
            .start_workout("Push".to_string(), None, 1_000)
            .expect("should start");
        // Nothing finished yet: nothing to continue
        assert_eq!(store.resumable_workout(1_100).expect("should read"), None);

        store.finish_workout(id, 2_000).expect("should finish");
        let resumable = store.resumable_workout(2_600).expect("should read");
        assert_eq!(resumable.map(|w| w.id), Some(id));

        store.resume_workout(id, 2_600).expect("should resume");
        let active = store.get_active_workout().expect("should read");
        let active = active.expect("should be active again");
        assert_eq!((active.id, active.finished_at), (id, None));
        // Started time is kept, so the history still says when it began
        assert_eq!(active.started_at, 1_000);
    }

    #[test]
    fn a_workout_cannot_be_continued_after_the_window() {
        let store = RiseStore::open_in_memory().expect("should open store");
        let id = store
            .start_workout("Push".to_string(), None, 1_000)
            .expect("should start");
        store.finish_workout(id, 2_000).expect("should finish");

        let late = 2_000 + RESUME_WINDOW_SECONDS + 1;
        assert_eq!(store.resumable_workout(late).expect("should read"), None);
        assert!(store.resume_workout(id, late).is_err());
        assert_eq!(store.get_active_workout().expect("should read"), None);
    }

    #[test]
    fn only_the_last_finished_workout_can_be_continued() {
        let store = RiseStore::open_in_memory().expect("should open store");
        let first = store
            .start_workout("First".to_string(), None, 1_000)
            .expect("should start");
        store.finish_workout(first, 1_500).expect("should finish");
        let second = store
            .start_workout("Second".to_string(), None, 2_000)
            .expect("should start");
        store.finish_workout(second, 2_500).expect("should finish");

        assert!(store.resume_workout(first, 2_600).is_err());
        store.resume_workout(second, 2_600).expect("should resume");
    }

    #[test]
    fn nothing_is_continued_while_another_workout_is_open() {
        let store = RiseStore::open_in_memory().expect("should open store");
        let first = store
            .start_workout("First".to_string(), None, 1_000)
            .expect("should start");
        store.finish_workout(first, 1_500).expect("should finish");
        store
            .start_workout("Second".to_string(), None, 2_000)
            .expect("should start");

        assert_eq!(store.resumable_workout(2_100).expect("should read"), None);
        assert!(store.resume_workout(first, 2_100).is_err());
    }

    #[test]
    fn rise_store_searches_catalogue_and_custom_exercises() {
        let store = RiseStore::open_in_memory().expect("should open in-memory store");

        let custom_id = store
            .create_custom_exercise(NewExercise::simple(
                "My Unique Rise Curl",
                LogType::WeightReps,
                vec![Muscle::Biceps],
            ))
            .expect("should create custom exercise");

        // Search custom exercise
        let custom_results = store
            .search_exercises(
                "unique rise".to_string(),
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                "en".to_string(),
            )
            .expect("search should succeed");
        assert_eq!(custom_results.len(), 1);
        assert_eq!(custom_results[0].id, custom_id);
        assert_eq!(custom_results[0].name, "My Unique Rise Curl");

        // Search catalogue exercise by muscle + name
        let barbell_results = store
            .search_exercises(
                "deadlift".to_string(),
                vec![],
                vec![Equipment::Barbell],
                vec![],
                vec![],
                vec![],
                vec![],
                "en".to_string(),
            )
            .expect("search should succeed");
        assert!(
            barbell_results
                .iter()
                .any(|ex| ex.name == "Barbell Deadlift")
        );

        // The same name twice is a validation error, not a storage error
        let duplicate = store.create_custom_exercise(NewExercise::simple(
            "My Unique Rise Curl",
            LogType::WeightReps,
            vec![Muscle::Biceps],
        ));
        assert!(matches!(duplicate, Err(StoreError::Validation(_))));

        // Empty name should fail validation
        let empty_err = store.create_custom_exercise(NewExercise::simple(
            "   ",
            LogType::RepsOnly,
            vec![Muscle::Chest],
        ));
        assert!(matches!(empty_err, Err(StoreError::Validation(_))));
    }
}
