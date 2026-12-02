use crate::rules::LogType;
use serde::{Deserialize, Serialize};

#[derive(Debug, PartialEq, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Equipment {
    Barbell,
    Dumbbell,
    #[serde(rename = "body only")]
    BodyOnly,
    Kettlebells,
    #[serde(rename = "exercise ball")]
    ExerciseBall,
    Cable,
    Bands,
    #[serde(rename = "foam roll")]
    FoamRoll,
    Machine,
    #[serde(rename = "medicine ball")]
    MedicineBall,
    #[serde(rename = "e-z curl bar")]
    EZCurlBar,
    Other,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Muscle {
    Abdominals,
    Abductors,
    Adductors,
    Biceps,
    Calves,
    Chest,
    Forearms,
    Glutes,
    Hamstrings,
    Lats,
    #[serde(rename = "lower back")]
    LowerBack,
    #[serde(rename = "middle back")]
    MiddleBack,
    Neck,
    Quadriceps,
    Shoulders,
    Traps,
    Triceps,
}

#[derive(Debug, PartialEq, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Force {
    Pull,
    Push,
    Static,
}

#[derive(Debug, PartialEq, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Level {
    Beginner,
    Intermediate,
    Expert,
}

#[derive(Debug, PartialEq, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Mechanic {
    Compound,
    Isolation,
}

#[derive(Debug, PartialEq, Serialize, Deserialize, uniffi::Enum)]
#[serde(rename_all = "lowercase")]
pub enum Category {
    Strength,
    Stretching,
    Plyometrics,
    Powerlifting,
    #[serde(rename = "olympic weightlifting")]
    OlympicWeightlifting,
    Strongman,
    Cardio,
}

// One exercise from the exercises.json
#[derive(Debug, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Exercise {
    pub name: String,
    pub force: Option<Force>,
    pub level: Level,
    pub mechanic: Option<Mechanic>,
    pub equipment: Option<Equipment>,
    pub primary_muscles: Vec<Muscle>,
    pub secondary_muscles: Vec<Muscle>,
    pub instructions: Vec<String>,
    pub category: Category,
    pub images: Vec<String>,
    pub id: String,
}

// Everything the user can fill in when creating a custom exercise.
// It has the same fields as a catalogue exercise, plus how its sets are logged.
#[derive(Debug, uniffi::Record)]
pub struct NewExercise {
    pub name: String,
    pub category: Category,
    pub equipment: Option<Equipment>,
    pub force: Option<Force>,
    pub level: Level,
    pub mechanic: Option<Mechanic>,
    pub primary_muscles: Vec<Muscle>,
    pub secondary_muscles: Vec<Muscle>,
    pub instructions: Vec<String>,
    // Paths of image files saved by the app (not the catalogue's relative names)
    pub images: Vec<String>,
    pub log_type: LogType,
}

#[cfg(test)]
impl NewExercise {
    // Shortcut for tests: only the fields that matter, sensible defaults for the rest
    pub fn simple(name: &str, log_type: LogType, primary_muscles: Vec<Muscle>) -> Self {
        Self {
            name: name.to_string(),
            category: Category::Strength,
            equipment: None,
            force: None,
            level: Level::Beginner,
            mechanic: None,
            primary_muscles,
            secondary_muscles: vec![],
            instructions: vec![],
            images: vec![],
            log_type,
        }
    }
}

// User biological sex for normative strength references
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum Sex {
    Male,
    Female,
}

// How dumbbell exercises are logged (per dumbbell or total pair weight)
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DumbbellWeightMode {
    PerDumbbell,
    Total,
}

// Set categorization for volume and 1RM calculation
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SetType {
    WarmUp,
    Normal,
}

// Tagged union for set performance data ensuring valid combinations
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum SetValue {
    WeightReps { weight_grams: u32, reps: u32 },
    RepsOnly { reps: u32 },
    Time { duration_seconds: u32 },
}

// Local user profile (single row in DB)
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UserProfile {
    pub id: i64,
    pub sex: Option<Sex>,
    pub birth_year: Option<u16>,
    pub height_cm: Option<u16>,
    pub dumbbell_weight_mode: DumbbellWeightMode,
    pub updated_at: i64,
}

// Body weight log entry over time
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct BodyWeightEntry {
    pub id: i64,
    pub weight_grams: u32,
    pub measured_at: i64,
}

// Reusable workout routine template
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Template {
    pub id: i64,
    pub name: String,
    pub notes: Option<String>,
    pub created_at: i64,
    pub is_favorite: bool,
}

// One exercise inside a template
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TemplateExercise {
    pub id: i64,
    pub template_id: i64,
    pub exercise_id: String,
    pub position: u32,
    pub target_sets: Option<u32>,
    // Reps, or seconds for timed exercises. None: not set.
    pub target_value: Option<u32>,
    pub rest_seconds: Option<u32>,
}

// Recorded workout session
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Workout {
    pub id: i64,
    pub template_id: Option<i64>,
    pub name: String,
    pub started_at: i64,
    pub finished_at: Option<i64>,
    pub notes: Option<String>,
}

// Exercise inside a workout session
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WorkoutExercise {
    pub id: i64,
    pub workout_id: i64,
    pub exercise_id: String,
    pub position: u32,
    pub notes: Option<String>,
}

// Single set entry logged in real-time
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SetEntry {
    pub id: i64,
    pub workout_exercise_id: i64,
    pub position: u32,
    pub set_type: SetType,
    pub value: SetValue,
    pub logged_at: i64,
    // False for a set copied from an old workout that the user did not confirm yet
    pub confirmed: bool,
}

// Domain validation functions
pub fn validate_set_value(value: &SetValue) -> bool {
    match value {
        SetValue::WeightReps { reps, .. } => *reps > 0,
        SetValue::RepsOnly { reps } => *reps > 0,
        SetValue::Time { duration_seconds } => *duration_seconds > 0,
    }
}

pub fn validate_birth_year(birth_year: u16, current_year: u16) -> bool {
    (1900..=current_year).contains(&birth_year)
}

pub fn validate_height_cm(height_cm: u16) -> bool {
    (50..=300).contains(&height_cm)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validate_set_value_rules() {
        assert!(validate_set_value(&SetValue::WeightReps {
            weight_grams: 0,
            reps: 10
        }));
        assert!(!validate_set_value(&SetValue::WeightReps {
            weight_grams: 50000,
            reps: 0
        }));
        assert!(validate_set_value(&SetValue::RepsOnly { reps: 15 }));
        assert!(!validate_set_value(&SetValue::RepsOnly { reps: 0 }));
        assert!(validate_set_value(&SetValue::Time {
            duration_seconds: 60
        }));
        assert!(!validate_set_value(&SetValue::Time {
            duration_seconds: 0
        }));
    }

    #[test]
    fn validate_user_profile_fields() {
        assert!(validate_birth_year(1995, 2026));
        assert!(!validate_birth_year(1899, 2026));
        assert!(!validate_birth_year(2030, 2026));

        assert!(validate_height_cm(175));
        assert!(!validate_height_cm(30));
        assert!(!validate_height_cm(350));
    }
}
