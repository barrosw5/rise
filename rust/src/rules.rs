use crate::model::{Category, Equipment, Exercise, Force};
use serde::{Deserialize, Serialize};

// Which values are recorded for each set of an exercise
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum LogType {
    WeightReps,
    RepsOnly,
    Time,
}

// Guesses the log type from the catalogue data. The first matching arm wins.
pub fn log_type(exercise: &Exercise) -> LogType {
    match (&exercise.category, &exercise.force, &exercise.equipment) {
        (Category::Cardio | Category::Stretching, _, _) => LogType::Time,
        // Holds such as the plank
        (_, Some(Force::Static), _) => LogType::Time,
        (Category::Plyometrics, _, _) => LogType::RepsOnly,
        (_, _, Some(Equipment::BodyOnly)) => LogType::RepsOnly,
        _ => LogType::WeightReps,
    }
}

// Turns "v1.2.3" or "1.2.3" into (1, 2, 3). Returns None if the text is not a valid version.
fn parse_version(text: &str) -> Option<(u32, u32, u32)> {
    let mut parts = text.trim().trim_start_matches('v').split('.');
    let major = parts.next()?.parse().ok()?;
    let minor = parts.next()?.parse().ok()?;
    let patch = parts.next()?.parse().ok()?;
    // Anything after the third number ("1.2.3.4") makes the version invalid
    if parts.next().is_some() {
        return None;
    }
    Some((major, minor, patch))
}

// True only if `latest` is strictly newer than `current`. Invalid versions give false,
// so the app never announces an update by mistake.
#[uniffi::export]
pub fn is_newer_version(latest: &str, current: &str) -> bool {
    match (parse_version(latest), parse_version(current)) {
        (Some(latest), Some(current)) => latest > current,
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::catalog::list_exercises;

    #[test]
    fn newer_version_is_detected() {
        assert!(is_newer_version("0.3.0", "0.2.0"));
        assert!(is_newer_version("1.0.0", "0.9.9"));
    }

    #[test]
    fn versions_compare_as_numbers_not_text() {
        assert!(is_newer_version("0.10.0", "0.9.0"));
    }

    #[test]
    fn same_or_older_version_is_not_newer() {
        assert!(!is_newer_version("0.2.0", "0.2.0"));
        assert!(!is_newer_version("0.1.9", "0.2.0"));
    }

    #[test]
    fn leading_v_is_accepted() {
        assert!(is_newer_version("v1.0.0", "0.2.0"));
    }

    #[test]
    fn invalid_versions_are_never_newer() {
        assert!(!is_newer_version("abc", "0.2.0"));
        assert!(!is_newer_version("1.0", "0.2.0"));
        assert!(!is_newer_version("1.0.0.1", "0.2.0"));
    }

    // Finds one exercise of the catalogue by its exact name
    fn exercise_named(name: &str) -> Exercise {
        list_exercises()
            .expect("the catalogue should load")
            .into_iter()
            .find(|exercise| exercise.name == name)
            .expect("the exercise should exist in the catalogue")
    }

    #[test]
    fn deadlift_logs_weight_and_reps() {
        let exercise = exercise_named("Barbell Deadlift");

        assert_eq!(log_type(&exercise), LogType::WeightReps);
    }

    #[test]
    fn bodyweight_exercises_log_reps_only() {
        for name in ["Pushups", "Pullups"] {
            assert_eq!(log_type(&exercise_named(name)), LogType::RepsOnly, "{name}");
        }
    }

    #[test]
    fn holds_and_cardio_log_time() {
        for name in ["Plank", "Side Bridge", "Running, Treadmill"] {
            assert_eq!(log_type(&exercise_named(name)), LogType::Time, "{name}");
        }
    }
}
