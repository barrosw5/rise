uniffi::setup_scaffolding!();
use serde::Deserialize;

#[uniffi::export]
pub fn greeting(name: String) -> String {
    format!("Hey {name}, ready to train?")
}

// One exercise from the exercises.json
#[derive(Debug, Deserialize, uniffi::Record)]
#[serde(rename_all = "camelCase")]
pub struct Exercise {
    pub name: String,
    pub force: Option<String>,
    pub level: String,
    pub mechanic: Option<String>,
    pub equipment: Option<String>,
    pub primary_muscles: Vec<String>,
    pub secondary_muscles: Vec<String>,
    pub instructions: Vec<String>,
    pub category: String,
    pub images: Vec<String>,
    pub id: String,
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