use crate::catalog::{load_exercises, matches_filters};
use crate::model::{Category, Equipment, Exercise, Force, Level, Mechanic, Muscle};
use crate::rules::{LogType, log_type};
use rusqlite::Connection;
use std::path::Path;
use std::sync::Mutex;

const MIGRATION_001: &str = include_str!("../migrations/001_init.sql");

// Helper that opens a connection and configures it
fn configure_connection(mut conn: Connection) -> Result<Connection, rusqlite::Error> {
    conn.execute_batch("PRAGMA foreign_keys = ON;")?;
    migrate(&conn)?;
    seed_exercises(&mut conn)?;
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

    Ok(())
}

pub fn seed_exercises(conn: &mut Connection) -> Result<(), rusqlite::Error> {
    let exercises = load_exercises()
        .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
    let tx = conn.transaction()?;

    {
        let mut stmt = tx.prepare_cached(
                    "INSERT OR IGNORE INTO exercise (
                        id, name, category, equipment, force, level, mechanic,
                        primary_muscles, secondary_muscles, instructions, images, log_type, is_custom
                    ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, 0);"
                )?;

        for ex in &exercises {
            let log_t = match log_type(ex) {
                LogType::WeightReps => "WeightReps",
                LogType::RepsOnly => "RepsOnly",
                LogType::Time => "Time",
            };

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

pub fn count_exercises(conn: &Connection) -> Result<u32, rusqlite::Error> {
    conn.query_row("SELECT COUNT(*) FROM exercise;", [], |row| row.get(0))
}

pub fn get_exercise(conn: &Connection, id: &str) -> Result<Exercise, rusqlite::Error> {
    conn.query_row(
        "SELECT id, name, category, equipment, force, level, mechanic,
                primary_muscles, secondary_muscles, instructions, images, log_type, is_custom
         FROM exercise WHERE id = ?1;",
        [id],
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
    let level = serde_json::from_str(&format!("\"{level_str}\""))
        .unwrap_or(crate::model::Level::Beginner);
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

pub fn create_custom_exercise(
    conn: &Connection,
    name: &str,
    log_type: &str,
    primary_muscles: &[Muscle],
) -> Result<String, rusqlite::Error> {
    // Generate a unique ID (e.g. "custom_" + sanitized name)
    let id = format!("custom_{}", name.trim().to_lowercase().replace(' ', "_"));
    let muscles_json = serde_json::to_string(primary_muscles)
        .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;

    conn.execute(
        "INSERT INTO exercise (
            id, name, category, level, primary_muscles, secondary_muscles, instructions, images, log_type, is_custom
        ) VALUES (?1, ?2, 'strength', 'beginner', ?3, '[]', '[]', '[]', ?4, 1);",
        rusqlite::params![id, name.trim(), muscles_json, log_type],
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
) -> Result<Vec<Exercise>, rusqlite::Error> {
    let query_lower = query.to_lowercase();
    let pattern = format!("%{query_lower}%");

    let mut stmt = conn.prepare(
        "SELECT id, name, category, equipment, force, level, mechanic,
                primary_muscles, secondary_muscles, instructions, images, log_type, is_custom
         FROM exercise
         WHERE lower(name) LIKE ?1
         ORDER BY name ASC;",
    )?;

    let exercises = stmt
        .query_map([pattern], row_to_exercise)?
        .collect::<Result<Vec<_>, _>>()?;

    let filtered = exercises
        .into_iter()
        .filter(|ex| {
            matches_filters(
                ex,
                &query_lower,
                muscles,
                equipment,
                forces,
                levels,
                mechanics,
                categories,
            )
        })
        .collect();

    Ok(filtered)
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum StoreError {
    #[error("storage error: {0}")]
    Db(#[from] rusqlite::Error),
    #[error("validation error: {0}")]
    Validation(String),
    #[error("internal lock error")]
    LockPoisoned,
}

#[derive(uniffi::Object)]
pub struct RiseStore {
    conn: Mutex<Connection>,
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

    // Returns total number of exercises (catalogue + custom) in the database
    pub fn exercise_count(&self) -> Result<u32, StoreError> {
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        let count = count_exercises(&conn)?;
        Ok(count)
    }

    // Searches unified exercises (catalogue + custom) directly in SQLite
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
        )?;
        Ok(matches)
    }

    // Creates a custom exercise in the database and returns its ID
    pub fn create_custom_exercise(
        &self,
        name: String,
        log_type: LogType,
        primary_muscles: Vec<Muscle>,
    ) -> Result<String, StoreError> {
        if name.trim().is_empty() {
            return Err(StoreError::Validation(
                "exercise name cannot be empty".to_string(),
            ));
        }
        let log_type_str = match log_type {
            LogType::WeightReps => "WeightReps",
            LogType::RepsOnly => "RepsOnly",
            LogType::Time => "Time",
        };
        let conn = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        let id = create_custom_exercise(&conn, &name, log_type_str, &primary_muscles)?;
        Ok(id)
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
    fn migration_applies_and_is_idempotent() {
        let conn = open_in_memory().expect("should open db");

        // Check that user_version is now 1
        let version: u32 = conn
            .query_row("PRAGMA user_version;", [], |row| row.get(0))
            .expect("should read version");
        assert_eq!(version, 1);

        // Running migrate a second time must not fail (idempotence)
        assert!(migrate(&conn).is_ok());

        let version_after: u32 = conn
            .query_row("PRAGMA user_version;", [], |row| row.get(0))
            .expect("should read version");
        assert_eq!(version_after, 1);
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
            "My Special Curl",
            "WeightReps",
            &[crate::model::Muscle::Biceps],
        )
        .expect("should insert custom exercise");

        assert!(custom_id.starts_with("custom_"));
        let new_count = count_exercises(&conn).expect("should count");
        assert_eq!(new_count, initial_count + 1);
    }

    #[test]
    fn rise_store_counts_exercises() {
        let store = RiseStore::open_in_memory().expect("should open in-memory store");
        let count = store.exercise_count().expect("should count exercises");
        assert!(count >= 800, "expected at least 800 exercises, got {count}");
    }

    #[test]
    fn rise_store_searches_catalogue_and_custom_exercises() {
        let store = RiseStore::open_in_memory().expect("should open in-memory store");

        let custom_id = store
            .create_custom_exercise(
                "My Unique Rise Curl".to_string(),
                LogType::WeightReps,
                vec![Muscle::Biceps],
            )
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
            )
            .expect("search should succeed");
        assert!(barbell_results.iter().any(|ex| ex.name == "Barbell Deadlift"));

        // Empty name should fail validation
        let empty_err = store.create_custom_exercise(
            "   ".to_string(),
            LogType::RepsOnly,
            vec![Muscle::Chest],
        );
        assert!(matches!(empty_err, Err(StoreError::Validation(_))));
    }
}
