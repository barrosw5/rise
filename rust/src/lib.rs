uniffi::setup_scaffolding!();
use serde::Deserialize;

#[derive(Debug, Deserialize, uniffi::Enum)]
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

#[derive(Debug, Deserialize, uniffi::Enum)]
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

// One exercise from the exercises.json
#[derive(Debug, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Exercise {
    pub name: String,
    pub force: Option<String>,
    pub level: String,
    pub mechanic: Option<String>,
    pub equipment: Option<Equipment>,
    pub primary_muscles: Vec<Muscle>,
    pub secondary_muscles: Vec<Muscle>,
    pub instructions: Vec<String>,
    pub category: String,
    pub images: Vec<String>,
    pub id: String,
}

#[uniffi::export]
pub fn greeting(name: String) -> String {
    format!("Hey {name}, ready to train?")
}

// Embedded at compile time
const EXERCISES_JSON: &str = include_str!("../data/exercises.json");

// Parses the embedded text into a list of exercises
pub fn load_exercises() -> Result<Vec<Exercise>, serde_json::Error> {
    serde_json::from_str(EXERCISES_JSON)
}

// Entry point for Kotlin: returns the whole exercise catalogue
#[uniffi::export]
pub fn list_exercises() -> Vec<Exercise> {
    load_exercises().expect("exercises.json should be valid")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn loads_exercises() {
        let exercises = load_exercises().expect("exercises.json should be valid");
        assert!(!exercises.is_empty());
    }
}