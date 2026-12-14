use crate::model::{Category, Equipment, Exercise, Force};
use serde::{Deserialize, Serialize};

// Which values are recorded for each set of an exercise.
// The first three are the kinds an exercise has by itself (the `exercise` table only accepts
// those). The others only exist inside a routine or a workout, when the user chose to log an
// exercise another way (for example a weighted plank: weight + time).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum LogType {
    WeightReps,
    RepsOnly,
    Time,
    WeightTime,
    RepsTime,
    WeightRepsTime,
}

// The three values a set can have, as switches
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct LogParts {
    pub weight: bool,
    pub reps: bool,
    pub time: bool,
}

// Which values a set of this kind needs
#[uniffi::export]
pub fn log_type_parts(log_type: LogType) -> LogParts {
    let (weight, reps, time) = match log_type {
        LogType::WeightReps => (true, true, false),
        LogType::RepsOnly => (false, true, false),
        LogType::Time => (false, false, true),
        LogType::WeightTime => (true, false, true),
        LogType::RepsTime => (false, true, true),
        LogType::WeightRepsTime => (true, true, true),
    };
    LogParts { weight, reps, time }
}

// The kind with exactly these values. None when there is nothing to count: a set needs
// repetitions or a time (a weight alone says nothing about what was done).
#[uniffi::export]
pub fn log_type_from_parts(parts: LogParts) -> Option<LogType> {
    match (parts.weight, parts.reps, parts.time) {
        (true, true, false) => Some(LogType::WeightReps),
        (false, true, false) => Some(LogType::RepsOnly),
        (false, false, true) => Some(LogType::Time),
        (true, false, true) => Some(LogType::WeightTime),
        (false, true, true) => Some(LogType::RepsTime),
        (true, true, true) => Some(LogType::WeightRepsTime),
        (_, false, false) => None,
    }
}

// The reps of one set, as fields: the left side (or all of them, when they are counted
// together) and the right side (None when counted together)
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct SideReps {
    pub left: u32,
    pub right: Option<u32>,
}

// The reps of a set done one way, read for the other way, to fill in the fields when an
// exercise is done differently from last time. 30 together become 15 per side (half each,
// rounded up); 15 left + 14 right together become 29. The same way: unchanged.
#[uniffi::export]
pub fn reps_for_mode(reps: u32, reps_right: Option<u32>, per_side: bool) -> SideReps {
    match (reps_right, per_side) {
        // Done together, asked per side
        (None, true) => {
            let half = reps.div_ceil(2);
            SideReps {
                left: half,
                right: Some(half),
            }
        }
        // Done per side, asked together
        (Some(right), false) => SideReps {
            left: reps + right,
            right: None,
        },
        // The same way
        (right, _) => SideReps { left: reps, right },
    }
}

impl LogType {
    // The text saved in the database (the same as the name of the variant)
    pub fn as_str(self) -> &'static str {
        match self {
            LogType::WeightReps => "WeightReps",
            LogType::RepsOnly => "RepsOnly",
            LogType::Time => "Time",
            LogType::WeightTime => "WeightTime",
            LogType::RepsTime => "RepsTime",
            LogType::WeightRepsTime => "WeightRepsTime",
        }
    }

    pub fn parse(text: &str) -> Option<LogType> {
        match text {
            "WeightReps" => Some(LogType::WeightReps),
            "RepsOnly" => Some(LogType::RepsOnly),
            "Time" => Some(LogType::Time),
            "WeightTime" => Some(LogType::WeightTime),
            "RepsTime" => Some(LogType::RepsTime),
            "WeightRepsTime" => Some(LogType::WeightRepsTime),
            _ => None,
        }
    }

    // True for the three kinds an exercise of the catalogue (or a custom one) can have
    pub fn is_basic(self) -> bool {
        matches!(
            self,
            LogType::WeightReps | LogType::RepsOnly | LogType::Time
        )
    }

    // True when a set of this kind fits a set value (the same three columns are filled)
    pub fn fits(self, value: &crate::model::SetValue) -> bool {
        let parts = log_type_parts(self);
        (parts.weight, parts.reps, parts.time)
            == (
                value.weight_grams().is_some(),
                value.reps().is_some(),
                value.duration_seconds().is_some(),
            )
    }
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

    #[test]
    fn every_kind_goes_to_parts_and_back() {
        for kind in [
            LogType::WeightReps,
            LogType::RepsOnly,
            LogType::Time,
            LogType::WeightTime,
            LogType::RepsTime,
            LogType::WeightRepsTime,
        ] {
            assert_eq!(log_type_from_parts(log_type_parts(kind)), Some(kind));
            assert_eq!(LogType::parse(kind.as_str()), Some(kind));
        }
    }

    #[test]
    fn a_weight_alone_or_nothing_is_not_a_kind() {
        let parts = |weight, reps, time| LogParts { weight, reps, time };
        assert_eq!(log_type_from_parts(parts(true, false, false)), None);
        assert_eq!(log_type_from_parts(parts(false, false, false)), None);
    }

    #[test]
    fn reps_move_between_together_and_per_side() {
        let side = |left, right| SideReps { left, right };
        // Together to per side: half each, rounded up
        assert_eq!(reps_for_mode(30, None, true), side(15, Some(15)));
        assert_eq!(reps_for_mode(15, None, true), side(8, Some(8)));
        // Per side to together: both sides added
        assert_eq!(reps_for_mode(15, Some(14), false), side(29, None));
        // The same way: nothing changes
        assert_eq!(reps_for_mode(15, Some(14), true), side(15, Some(14)));
        assert_eq!(reps_for_mode(30, None, false), side(30, None));
    }
}
