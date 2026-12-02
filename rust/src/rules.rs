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

#[cfg(test)]
mod tests {
    use super::*;
    use crate::catalog::list_exercises;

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
