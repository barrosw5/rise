// Sharing a routine (a template) as a file: the exercises of the routine, with the targets
// (sets, reps or seconds, rest), and the CUSTOM exercises it uses, complete, with the names of
// their images. No weights: a routine has none.
//
// Rust only deals with the data. The file itself (a zip with `routine.json` and the images) is
// made and opened by the Kotlin side, which also gives new paths to the images it saves.
//
// A file that arrives from outside can contain anything, so it is checked before it is used:
// size limits, a known format and version, and image paths that can only point inside the
// images folder of the app.

use std::collections::HashMap;

use rusqlite::{Connection, OptionalExtension, params};
use serde::{Deserialize, Serialize};

use crate::db::{
    RiseStore, StoreError, create_custom_exercise, custom_exercise_id, get_exercise, get_log_type,
};
use crate::model::{Category, Equipment, Force, Level, Mechanic, Muscle, NewExercise};
use crate::rules::LogType;

// Written in the file, so a future version can tell what it is reading. It is NOT the name of
// the app, so renaming the app never breaks old files.
pub const FORMAT: &str = "workout-routine";
pub const VERSION: u32 = 1;

// Where the app keeps the images of custom exercises (see ImageStore.kt)
pub const IMAGE_FOLDER: &str = "exercise_images/";

pub const MAX_JSON_BYTES: usize = 1_000_000;
const MAX_ITEMS: usize = 60;
const MAX_CUSTOM: usize = 30;
const MAX_IMAGES_PER_EXERCISE: usize = 5;
const MAX_LINES: usize = 50;
const MAX_TEXT: usize = 2_000;
const MAX_NAME: usize = 100;

const INVALID: &str = "invalid routine file";
const TOO_NEW: &str = "this routine file needs a newer version of the app";
const NOTHING: &str = "this routine file has no exercise that can be imported";

// ---------------------------------------------------------------------------
// The file
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize)]
struct RoutineFile {
    format: String,
    version: u32,
    name: String,
    notes: Option<String>,
    // Added in 1.3.0: the rest of the whole routine (files made before have none)
    #[serde(default, skip_serializing_if = "Option::is_none")]
    rest_seconds: Option<u32>,
    exercises: Vec<RoutineItem>,
    custom_exercises: Vec<SharedExercise>,
}

#[derive(Serialize, Deserialize)]
struct RoutineItem {
    exercise_id: String,
    target_sets: Option<u32>,
    target_value: Option<u32>,
    rest_seconds: Option<u32>,
    // Added in 1.3.0: how this exercise is logged in the routine (None: its own kind)
    #[serde(default, skip_serializing_if = "Option::is_none")]
    log_type: Option<LogType>,
    // Added in 1.4.0: reps counted for each side (left out of the file when false)
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    per_side: bool,
}

#[derive(Serialize, Deserialize)]
struct SharedExercise {
    // The id on the phone that shared it: only used to link the items to this exercise
    id: String,
    name: String,
    category: Category,
    equipment: Option<Equipment>,
    force: Option<Force>,
    level: Level,
    mechanic: Option<Mechanic>,
    primary_muscles: Vec<Muscle>,
    secondary_muscles: Vec<Muscle>,
    instructions: Vec<String>,
    // Paths as they are in the phone that shared it (`exercise_images/<name>.jpg`)
    images: Vec<String>,
    log_type: LogType,
}

// What Kotlin needs to build the file: the text for `routine.json` and the images to put in it
#[derive(Debug, uniffi::Record)]
pub struct RoutineExport {
    pub json: String,
    pub image_paths: Vec<String>,
}

// What Kotlin shows before importing
#[derive(Debug, uniffi::Record)]
pub struct RoutinePreview {
    pub name: String,
    // Exercises that will be in the routine
    pub exercise_count: u32,
    // The names of the custom exercises that will be created
    pub custom_exercises: Vec<String>,
    // Exercises of the file that this app does not know (they are left out)
    pub skipped: u32,
    // Images that the file should bring, as written in the file
    pub image_paths: Vec<String>,
}

// ---------------------------------------------------------------------------
// Checks
// ---------------------------------------------------------------------------

fn invalid(message: &str) -> StoreError {
    StoreError::Validation(message.to_string())
}

// `exercise_images/<letters, digits, - _ .>.jpg`: it can never leave the folder of the images
fn valid_image_path(path: &str) -> bool {
    let Some(name) = path.strip_prefix(IMAGE_FOLDER) else {
        return false;
    };
    !name.is_empty()
        && name.len() <= 100
        && name.ends_with(".jpg")
        && !name.contains("..")
        && name
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.'))
}

fn valid_text(text: &str, max: usize) -> bool {
    text.chars().count() <= max
}

fn parse(json: &str) -> Result<RoutineFile, StoreError> {
    if json.len() > MAX_JSON_BYTES {
        return Err(invalid(INVALID));
    }
    let file: RoutineFile = serde_json::from_str(json).map_err(|_| invalid(INVALID))?;
    if file.format != FORMAT {
        return Err(invalid(INVALID));
    }
    if file.version > VERSION {
        return Err(invalid(TOO_NEW));
    }
    if file.version == 0 {
        return Err(invalid(INVALID));
    }

    let name_ok = !file.name.trim().is_empty() && valid_text(&file.name, MAX_NAME);
    let notes_ok = file
        .notes
        .as_deref()
        .is_none_or(|n| valid_text(n, MAX_TEXT));
    if !name_ok
        || !notes_ok
        || file.exercises.len() > MAX_ITEMS
        || file.custom_exercises.len() > MAX_CUSTOM
        || file
            .exercises
            .iter()
            .any(|i| !valid_text(&i.exercise_id, 200))
    {
        return Err(invalid(INVALID));
    }

    for exercise in &file.custom_exercises {
        let lines_ok = |lines: &[String]| {
            lines.len() <= MAX_LINES && lines.iter().all(|l| valid_text(l, MAX_TEXT))
        };
        if exercise.name.trim().is_empty()
            || !valid_text(&exercise.name, MAX_NAME)
            || !valid_text(&exercise.id, 200)
            || !lines_ok(&exercise.instructions)
            || exercise.images.len() > MAX_IMAGES_PER_EXERCISE
            || !exercise.images.iter().all(|p| valid_image_path(p))
        {
            return Err(invalid(INVALID));
        }
    }
    Ok(file)
}

fn exercise_exists(conn: &Connection, id: &str) -> Result<bool, rusqlite::Error> {
    conn.query_row(
        "SELECT EXISTS(SELECT 1 FROM exercise WHERE id = ?1);",
        [id],
        |row| row.get(0),
    )
}

// An item can be imported when it is a custom exercise that comes in the file, or an exercise
// this app already has. A "custom_" id that is NOT in the file is never linked to what the
// receiver happens to have under the same name.
fn is_importable(
    conn: &Connection,
    item: &RoutineItem,
    customs: &[SharedExercise],
) -> Result<bool, rusqlite::Error> {
    if customs.iter().any(|c| c.id == item.exercise_id) {
        return Ok(true);
    }
    if item.exercise_id.starts_with("custom_") {
        return Ok(false);
    }
    exercise_exists(conn, &item.exercise_id)
}

// "Curl", then "Curl (2)", "Curl (3)"... the first one that is free
fn free_name(conn: &Connection, name: &str) -> Result<String, rusqlite::Error> {
    let base = name.trim();
    let mut candidate = base.to_string();
    let mut number = 2;
    while exercise_exists(conn, &custom_exercise_id(&candidate))? {
        candidate = format!("{base} ({number})");
        number += 1;
    }
    Ok(candidate)
}

// ---------------------------------------------------------------------------
// The store
// ---------------------------------------------------------------------------

#[uniffi::export]
impl RiseStore {
    // The routine as text, plus the images it needs
    pub fn export_routine(&self, template_id: i64) -> Result<RoutineExport, StoreError> {
        let conn = self.lock()?;
        let (name, notes, rest_seconds): (String, Option<String>, Option<u32>) = conn
            .query_row(
                "SELECT name, notes, rest_seconds FROM template WHERE id = ?1;",
                [template_id],
                |row| Ok((row.get(0)?, row.get(1)?, row.get(2)?)),
            )
            .optional()?
            .ok_or_else(|| invalid("template not found"))?;

        let mut stmt = conn.prepare(
            "SELECT exercise_id, target_sets, target_value, rest_seconds, log_type, per_side
             FROM template_exercise WHERE template_id = ?1 ORDER BY position ASC;",
        )?;
        let items = stmt
            .query_map([template_id], |row| {
                let log_type: Option<String> = row.get(4)?;
                Ok(RoutineItem {
                    exercise_id: row.get(0)?,
                    target_sets: row.get(1)?,
                    target_value: row.get(2)?,
                    rest_seconds: row.get(3)?,
                    log_type: log_type.as_deref().and_then(LogType::parse),
                    per_side: row.get(5)?,
                })
            })?
            .collect::<Result<Vec<_>, _>>()?;

        // Only the custom exercises are written out; the others are found by id
        let mut custom_exercises: Vec<SharedExercise> = Vec::new();
        for item in &items {
            if custom_exercises.iter().any(|c| c.id == item.exercise_id) {
                continue;
            }
            let is_custom: Option<bool> = conn
                .query_row(
                    "SELECT is_custom FROM exercise WHERE id = ?1;",
                    [&item.exercise_id],
                    |row| row.get(0),
                )
                .optional()?;
            if is_custom != Some(true) {
                continue;
            }
            let exercise = get_exercise(&conn, &item.exercise_id, "en")?;
            custom_exercises.push(SharedExercise {
                log_type: get_log_type(&conn, &exercise.id)?,
                id: exercise.id,
                name: exercise.name,
                category: exercise.category,
                equipment: exercise.equipment,
                force: exercise.force,
                level: exercise.level,
                mechanic: exercise.mechanic,
                primary_muscles: exercise.primary_muscles,
                secondary_muscles: exercise.secondary_muscles,
                instructions: exercise.instructions,
                images: exercise
                    .images
                    .into_iter()
                    .filter(|p| valid_image_path(p))
                    .take(MAX_IMAGES_PER_EXERCISE)
                    .collect(),
            });
        }

        let mut image_paths: Vec<String> = Vec::new();
        for path in custom_exercises.iter().flat_map(|c| c.images.iter()) {
            if !image_paths.contains(path) {
                image_paths.push(path.clone());
            }
        }

        let file = RoutineFile {
            format: FORMAT.to_string(),
            version: VERSION,
            name,
            notes,
            rest_seconds,
            exercises: items,
            custom_exercises,
        };
        let json = serde_json::to_string(&file).map_err(|_| invalid(INVALID))?;
        Ok(RoutineExport { json, image_paths })
    }

    // Reads and checks a file that arrived, and says what importing it would do. Changes nothing.
    pub fn preview_routine(&self, json: String) -> Result<RoutinePreview, StoreError> {
        let file = parse(&json)?;
        let conn = self.lock()?;

        let mut kept = 0u32;
        let mut skipped = 0u32;
        let mut used: Vec<&str> = Vec::new();
        for item in &file.exercises {
            if is_importable(&conn, item, &file.custom_exercises)? {
                kept += 1;
                used.push(&item.exercise_id);
            } else {
                skipped += 1;
            }
        }

        let customs: Vec<&SharedExercise> = file
            .custom_exercises
            .iter()
            .filter(|c| used.contains(&c.id.as_str()))
            .collect();
        let mut image_paths: Vec<String> = Vec::new();
        for path in customs.iter().flat_map(|c| c.images.iter()) {
            if !image_paths.contains(path) {
                image_paths.push(path.clone());
            }
        }
        Ok(RoutinePreview {
            name: file.name.trim().to_string(),
            exercise_count: kept,
            custom_exercises: customs.iter().map(|c| c.name.trim().to_string()).collect(),
            skipped,
            image_paths,
        })
    }

    // Creates the routine and its custom exercises, all or nothing. `images` says where each
    // image of the file was saved on this phone (old path -> new path). An image that is not in
    // the map is left out. Returns the id of the new routine.
    pub fn import_routine(
        &self,
        json: String,
        images: HashMap<String, String>,
        created_at: i64,
    ) -> Result<i64, StoreError> {
        let file = parse(&json)?;
        let conn = self.lock()?;
        let tx = conn.unchecked_transaction()?;

        let RoutineFile {
            name,
            notes,
            rest_seconds,
            exercises,
            custom_exercises,
            ..
        } = file;

        // Which items can be imported (decided before creating anything)
        let mut kept: Vec<&RoutineItem> = Vec::new();
        for item in &exercises {
            if is_importable(&tx, item, &custom_exercises)? {
                kept.push(item);
            }
        }
        if kept.is_empty() {
            return Err(invalid(NOTHING));
        }

        // The custom exercises that are used, with the id they get here
        let mut new_ids: HashMap<String, String> = HashMap::new();
        for shared in custom_exercises {
            if !kept.iter().any(|i| i.exercise_id == shared.id) {
                continue;
            }
            let new_images = shared
                .images
                .iter()
                .filter_map(|old| images.get(old))
                .filter(|new| valid_image_path(new))
                .cloned()
                .collect();
            let new_id = create_custom_exercise(
                &tx,
                &NewExercise {
                    name: free_name(&tx, &shared.name)?,
                    category: shared.category,
                    equipment: shared.equipment,
                    force: shared.force,
                    level: shared.level,
                    mechanic: shared.mechanic,
                    primary_muscles: shared.primary_muscles,
                    secondary_muscles: shared.secondary_muscles,
                    instructions: shared.instructions,
                    images: new_images,
                    // An exercise itself only has a basic kind; a mixed one in a file is
                    // read as weight and reps (the routine item can still mix them)
                    log_type: if shared.log_type.is_basic() {
                        shared.log_type
                    } else {
                        LogType::WeightReps
                    },
                },
            )?;
            new_ids.insert(shared.id, new_id);
        }

        tx.execute(
            "INSERT INTO template (name, notes, created_at, rest_seconds)
             VALUES (?1, ?2, ?3, ?4);",
            params![name.trim(), notes, created_at, rest_seconds],
        )?;
        let template_id = tx.last_insert_rowid();
        for (position, item) in kept.iter().enumerate() {
            let exercise_id = new_ids.get(&item.exercise_id).unwrap_or(&item.exercise_id);
            tx.execute(
                "INSERT INTO template_exercise
                     (template_id, exercise_id, position, target_sets, rest_seconds, target_value,
                      log_type, per_side)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8);",
                params![
                    template_id,
                    exercise_id,
                    position as i64,
                    item.target_sets,
                    item.rest_seconds,
                    item.target_value,
                    item.log_type.map(LogType::as_str),
                    item.per_side
                ],
            )?;
        }
        tx.commit()?;
        Ok(template_id)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const DEADLIFT: &str = "Barbell_Deadlift";

    fn store() -> RiseStore {
        RiseStore::open_in_memory().expect("should open store")
    }

    // A custom curl with two images (one is not valid), and a routine with it and a deadlift
    fn routine_with_custom_exercise(store: &RiseStore) -> i64 {
        let curl = store
            .create_custom_exercise(NewExercise {
                name: "My Curl".to_string(),
                category: Category::Strength,
                equipment: Some(Equipment::Dumbbell),
                force: Some(Force::Pull),
                level: Level::Intermediate,
                mechanic: Some(Mechanic::Isolation),
                primary_muscles: vec![Muscle::Biceps],
                secondary_muscles: vec![Muscle::Forearms],
                instructions: vec!["Curl it".to_string(), "Slowly".to_string()],
                images: vec![
                    "exercise_images/a.jpg".to_string(),
                    "somewhere/else.jpg".to_string(),
                ],
                log_type: LogType::WeightReps,
            })
            .expect("should create");
        let template = store
            .create_template("Arms".to_string(), Some("Fun".to_string()), 10)
            .expect("should create template");
        store
            .add_template_exercise(template, DEADLIFT.to_string())
            .expect("should add");
        let item = store
            .add_template_exercise(template, curl)
            .expect("should add");
        store
            .update_template_exercise(item, Some(4), Some(12), Some(75))
            .expect("should update");
        template
    }

    fn images(pairs: &[(&str, &str)]) -> HashMap<String, String> {
        pairs
            .iter()
            .map(|(a, b)| (a.to_string(), b.to_string()))
            .collect()
    }

    #[test]
    fn image_paths_cannot_leave_the_folder() {
        assert!(valid_image_path("exercise_images/abc-123_x.jpg"));
        assert!(!valid_image_path("exercise_images/../secret.jpg"));
        assert!(!valid_image_path("exercise_images/a/b.jpg"));
        assert!(!valid_image_path("/data/x.jpg"));
        assert!(!valid_image_path("exercise_images/a.png"));
        assert!(!valid_image_path("exercise_images/"));
        assert!(!valid_image_path("other/a.jpg"));
    }

    #[test]
    fn export_writes_only_the_custom_exercises_and_their_valid_images() {
        let a = store();
        let template = routine_with_custom_exercise(&a);
        let export = a.export_routine(template).expect("should export");

        // Only the valid image is listed
        assert_eq!(export.image_paths, vec!["exercise_images/a.jpg"]);
        let file: RoutineFile = serde_json::from_str(&export.json).expect("should be json");
        assert_eq!((file.format.as_str(), file.version), (FORMAT, VERSION));
        assert_eq!(file.exercises.len(), 2);
        assert_eq!(file.custom_exercises.len(), 1);
        assert_eq!(file.custom_exercises[0].name, "My Curl");
        // The catalogue exercise is only an id
        assert_eq!(file.exercises[0].exercise_id, DEADLIFT);
    }

    #[test]
    fn a_routine_goes_from_one_phone_to_another_complete() {
        let a = store();
        let template = routine_with_custom_exercise(&a);
        let export = a.export_routine(template).expect("should export");

        let b = store();
        let preview = b.preview_routine(export.json.clone()).expect("should read");
        assert_eq!(preview.name, "Arms");
        assert_eq!(preview.exercise_count, 2);
        assert_eq!(preview.custom_exercises, vec!["My Curl"]);
        assert_eq!(preview.skipped, 0);
        assert_eq!(preview.image_paths, vec!["exercise_images/a.jpg"]);

        let new_id = b
            .import_routine(
                export.json,
                images(&[("exercise_images/a.jpg", "exercise_images/new.jpg")]),
                99,
            )
            .expect("should import");

        let template = b
            .get_template(new_id)
            .expect("should read")
            .expect("exists");
        assert_eq!(
            (template.name.as_str(), template.notes.as_deref()),
            ("Arms", Some("Fun"))
        );
        assert_eq!(template.created_at, 99);

        let items = b.list_template_exercises(new_id).expect("should list");
        assert_eq!(items.len(), 2);
        assert_eq!(
            (items[0].exercise_id.as_str(), items[0].position),
            (DEADLIFT, 0)
        );
        assert_eq!(items[1].exercise_id, "custom_my_curl");
        assert_eq!(
            (
                items[1].target_sets,
                items[1].target_value,
                items[1].rest_seconds
            ),
            (Some(4), Some(12), Some(75))
        );

        // The custom exercise came complete, with the image saved on this phone
        let curl = b
            .get_exercise("custom_my_curl".to_string(), "en".to_string())
            .expect("should exist");
        assert_eq!(curl.name, "My Curl");
        assert_eq!(curl.equipment, Some(Equipment::Dumbbell));
        assert_eq!(curl.primary_muscles, vec![Muscle::Biceps]);
        assert_eq!(curl.secondary_muscles, vec![Muscle::Forearms]);
        assert_eq!(curl.instructions, vec!["Curl it", "Slowly"]);
        assert_eq!(curl.images, vec!["exercise_images/new.jpg"]);
        assert_eq!(
            b.exercise_log_type("custom_my_curl".to_string())
                .expect("should read"),
            LogType::WeightReps
        );
    }

    #[test]
    fn a_name_that_already_exists_gets_a_number() {
        let a = store();
        let template = routine_with_custom_exercise(&a);
        let json = a.export_routine(template).expect("should export").json;

        // The same phone already has "My Curl"
        let first = a
            .import_routine(json.clone(), HashMap::new(), 1)
            .expect("should import");
        let items = a.list_template_exercises(first).expect("should list");
        assert_eq!(items[1].exercise_id, "custom_my_curl_(2)");
        let curl = a
            .get_exercise("custom_my_curl_(2)".to_string(), "en".to_string())
            .expect("should exist");
        assert_eq!(curl.name, "My Curl (2)");
        // The image was not in the map, so it is left out
        assert!(curl.images.is_empty());

        let second = a
            .import_routine(json, HashMap::new(), 2)
            .expect("should import");
        let items = a.list_template_exercises(second).expect("should list");
        assert_eq!(items[1].exercise_id, "custom_my_curl_(3)");
    }

    #[test]
    fn exercises_this_app_does_not_know_are_left_out() {
        let json = serde_json::json!({
            "format": FORMAT, "version": 1, "name": "Mixed", "notes": null,
            "exercises": [
                {"exercise_id": DEADLIFT, "target_sets": 3, "target_value": 5, "rest_seconds": 120},
                {"exercise_id": "Not_In_This_Catalogue", "target_sets": null,
                 "target_value": null, "rest_seconds": null},
                // A custom id that is not in the file is never linked to a local exercise
                {"exercise_id": "custom_my_curl", "target_sets": null,
                 "target_value": null, "rest_seconds": null}
            ],
            "custom_exercises": []
        })
        .to_string();

        let b = store();
        // The receiver does have a "custom_my_curl"
        b.create_custom_exercise(NewExercise::simple(
            "My Curl",
            LogType::WeightReps,
            vec![Muscle::Biceps],
        ))
        .expect("should create");

        let preview = b.preview_routine(json.clone()).expect("should read");
        assert_eq!((preview.exercise_count, preview.skipped), (1, 2));

        let id = b
            .import_routine(json, HashMap::new(), 1)
            .expect("should import");
        let items = b.list_template_exercises(id).expect("should list");
        assert_eq!(items.len(), 1);
        assert_eq!(
            (items[0].exercise_id.as_str(), items[0].position),
            (DEADLIFT, 0)
        );
    }

    #[test]
    fn a_file_with_nothing_to_import_creates_nothing() {
        let json = serde_json::json!({
            "format": FORMAT, "version": 1, "name": "Empty", "notes": null,
            "exercises": [], "custom_exercises": []
        })
        .to_string();
        let b = store();
        assert!(b.import_routine(json, HashMap::new(), 1).is_err());
        assert!(
            b.list_templates()
                .expect("should list")
                .iter()
                .all(|t| t.name != "Empty")
        );
    }

    fn file_with(change: impl FnOnce(&mut serde_json::Value)) -> String {
        let a = store();
        let template = routine_with_custom_exercise(&a);
        let mut value: serde_json::Value =
            serde_json::from_str(&a.export_routine(template).expect("should export").json)
                .expect("should be json");
        change(&mut value);
        value.to_string()
    }

    #[test]
    fn files_that_are_wrong_are_refused() {
        let b = store();
        let refused = |json: String| b.preview_routine(json).is_err();

        assert!(refused("not json".to_string()));
        assert!(refused(
            file_with(|v| v["format"] = "something-else".into())
        ));
        assert!(refused(file_with(|v| v["version"] = 0.into())));
        assert!(refused(file_with(|v| v["name"] = "   ".into())));
        assert!(refused(file_with(|v| v["name"] = "x".repeat(101).into())));
        // An image path that tries to leave the folder
        assert!(refused(file_with(|v| {
            v["custom_exercises"][0]["images"] = serde_json::json!(["exercise_images/../x.jpg"]);
        })));
        // Too many exercises
        assert!(refused(file_with(|v| {
            let item = v["exercises"][0].clone();
            v["exercises"] = serde_json::Value::Array(vec![item; MAX_ITEMS + 1]);
        })));
        // Too big
        assert!(refused("x".repeat(MAX_JSON_BYTES + 1)));
        // A file that is fine is accepted
        assert!(!refused(file_with(|_| {})));
    }

    #[test]
    fn a_newer_version_says_so() {
        let b = store();
        let err = b
            .preview_routine(file_with(|v| v["version"] = (VERSION + 1).into()))
            .expect_err("should refuse");
        assert_eq!(err.to_string(), TOO_NEW);
    }

    #[test]
    fn an_image_path_from_the_map_that_is_not_safe_is_ignored() {
        let a = store();
        let template = routine_with_custom_exercise(&a);
        let json = a.export_routine(template).expect("should export").json;

        let b = store();
        let id = b
            .import_routine(
                json,
                images(&[("exercise_images/a.jpg", "../../etc/passwd")]),
                1,
            )
            .expect("should import");
        let items = b.list_template_exercises(id).expect("should list");
        let curl = b
            .get_exercise(items[1].exercise_id.clone(), "en".to_string())
            .expect("should exist");
        assert!(curl.images.is_empty());
    }
}
