use crate::model::{Category, Equipment, Exercise, Force, Level, Mechanic, Muscle};

// Everything that can go wrong with the exercise catalogue
#[derive(Debug, thiserror::Error, uniffi::Error)]
// Kotlin only receives the message, not the inner error value
#[uniffi(flat_error)]
pub enum CatalogError {
    #[error("invalid exercise catalogue: {0}")]
    InvalidJson(#[from] serde_json::Error),
}

// Embedded at compile time
const EXERCISES_JSON: &str = include_str!("../data/exercises.json");

// Parses the embedded text into a list of exercises
pub fn load_exercises() -> Result<Vec<Exercise>, serde_json::Error> {
    serde_json::from_str(EXERCISES_JSON)
}

// Entry point for Kotlin: returns the whole exercise catalogue
#[uniffi::export]
pub fn list_exercises() -> Result<Vec<Exercise>, CatalogError> {
    // "?" converts the serde_json error into a CatalogError
    Ok(load_exercises()?)
}

// Shared filter predicate used by both the JSON catalogue and the SQLite store
pub fn matches_filters(
    exercise: &Exercise,
    query_lowercase: &str,
    muscles: &[Muscle],
    equipment: &[Equipment],
    forces: &[Force],
    levels: &[Level],
    mechanics: &[Mechanic],
    categories: &[Category],
) -> bool {
    let name_ok = exercise.name.to_lowercase().contains(query_lowercase);

    // At least one of the primary muscles was chosen
    let muscle_ok =
        muscles.is_empty() || exercise.primary_muscles.iter().any(|m| muscles.contains(m));

    // Optional fields: a missing value never matches a chosen one
    let equipment_ok = equipment.is_empty()
        || exercise
            .equipment
            .as_ref()
            .is_some_and(|e| equipment.contains(e));

    let force_ok =
        forces.is_empty() || exercise.force.as_ref().is_some_and(|f| forces.contains(f));

    let mechanic_ok = mechanics.is_empty()
        || exercise
            .mechanic
            .as_ref()
            .is_some_and(|m| mechanics.contains(m));

    // Required fields: the value is always there
    let level_ok = levels.is_empty() || levels.contains(&exercise.level);
    let category_ok = categories.is_empty() || categories.contains(&exercise.category);

    name_ok
        && muscle_ok
        && equipment_ok
        && force_ok
        && level_ok
        && mechanic_ok
        && category_ok
}

// Returns the exercises that match the name query and every filter.
// An empty filter list means "do not filter".
#[uniffi::export]
pub fn search_exercises(
    query: String,
    muscles: Vec<Muscle>,
    equipment: Vec<Equipment>,
    forces: Vec<Force>,
    levels: Vec<Level>,
    mechanics: Vec<Mechanic>,
    categories: Vec<Category>,
) -> Result<Vec<Exercise>, CatalogError> {
    let query = query.to_lowercase();

    let matches = list_exercises()?
        .into_iter()
        .filter(|exercise| {
            matches_filters(
                exercise,
                &query,
                &muscles,
                &equipment,
                &forces,
                &levels,
                &mechanics,
                &categories,
            )
        })
        .collect();

    Ok(matches)
}

#[cfg(test)]
mod tests {
    use super::*;

    // Searches by name only, with every filter empty
    fn search_by_name(query: &str) -> Vec<Exercise> {
        search_exercises(
            query.to_string(),
            vec![],
            vec![],
            vec![],
            vec![],
            vec![],
            vec![],
        )
        .expect("the search should work")
    }

    #[test]
    fn loads_exercises() {
        let exercises = load_exercises().expect("exercises.json should be valid");
        assert!(!exercises.is_empty());
    }

    #[test]
    fn search_ignores_case() {
        let results = search_by_name("BENCH press");

        assert!(!results.is_empty());
        assert!(
            results
                .iter()
                .all(|e| e.name.to_lowercase().contains("bench press"))
        );
    }

    #[test]
    fn empty_search_returns_everything() {
        let results = search_by_name("");

        let everything = list_exercises().expect("the catalogue should load");

        assert_eq!(results.len(), everything.len());
    }

    #[test]
    fn filters_by_muscle() {
        let results = search_exercises(
            String::new(),
            vec![Muscle::Chest],
            vec![],
            vec![],
            vec![],
            vec![],
            vec![],
        )
        .expect("the search should work");

        assert!(!results.is_empty());
        assert!(
            results
                .iter()
                .all(|e| e.primary_muscles.contains(&Muscle::Chest))
        );
    }

    #[test]
    fn combines_optional_and_required_filters() {
        let results = search_exercises(
            String::new(),
            vec![],
            vec![],
            vec![Force::Push],
            vec![Level::Beginner],
            vec![Mechanic::Compound],
            vec![Category::Strength],
        )
        .expect("the search should work");

        assert!(!results.is_empty());
        assert!(results.iter().all(|e| {
            e.force == Some(Force::Push)
                && e.level == Level::Beginner
                && e.mechanic == Some(Mechanic::Compound)
                && e.category == Category::Strength
        }));
    }

    #[test]
    fn unknown_search_returns_nothing() {
        let results = search_by_name("xyzxyz");

        assert!(results.is_empty());
    }
}
