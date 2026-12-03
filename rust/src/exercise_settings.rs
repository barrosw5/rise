// Per-exercise settings for the double progression: the rep range and the weight step.
// Without a row, the app uses its defaults (see DEFAULT_REP_MIN / DEFAULT_REP_MAX in Kotlin).

use crate::db::{RiseStore, StoreError};
use rusqlite::{OptionalExtension, params};

const MAX_REPS: u32 = 100;
const MAX_STEP_GRAMS: u32 = 100_000;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct ProgressionSettings {
    pub rep_min: u32,
    pub rep_max: u32,
    pub step_grams: u32,
}

// The same rules the table enforces, checked first so the user gets a clear message
pub fn validate_progression(settings: &ProgressionSettings) -> Result<(), StoreError> {
    if settings.rep_min == 0 || settings.rep_min > settings.rep_max || settings.rep_max > MAX_REPS {
        return Err(StoreError::Validation(
            "the rep range must go from 1 up to 100, with the minimum not above the maximum"
                .to_string(),
        ));
    }
    if settings.step_grams == 0 || settings.step_grams > MAX_STEP_GRAMS {
        return Err(StoreError::Validation(
            "the weight step must be between 0 and 100 kg".to_string(),
        ));
    }
    Ok(())
}

#[uniffi::export]
impl RiseStore {
    // None: the user never changed it, so the defaults apply
    pub fn get_progression_settings(
        &self,
        exercise_id: String,
    ) -> Result<Option<ProgressionSettings>, StoreError> {
        let conn = self.lock()?;
        Ok(conn
            .query_row(
                "SELECT rep_min, rep_max, step_grams FROM exercise_progression
                 WHERE exercise_id = ?1;",
                [exercise_id],
                |row| {
                    Ok(ProgressionSettings {
                        rep_min: row.get(0)?,
                        rep_max: row.get(1)?,
                        step_grams: row.get(2)?,
                    })
                },
            )
            .optional()?)
    }

    pub fn set_progression_settings(
        &self,
        exercise_id: String,
        settings: ProgressionSettings,
    ) -> Result<(), StoreError> {
        validate_progression(&settings)?;
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO exercise_progression (exercise_id, rep_min, rep_max, step_grams)
             VALUES (?1, ?2, ?3, ?4)
             ON CONFLICT(exercise_id) DO UPDATE SET
                 rep_min = excluded.rep_min,
                 rep_max = excluded.rep_max,
                 step_grams = excluded.step_grams;",
            params![
                exercise_id,
                settings.rep_min,
                settings.rep_max,
                settings.step_grams
            ],
        )?;
        Ok(())
    }

    // Back to the defaults
    pub fn clear_progression_settings(&self, exercise_id: String) -> Result<(), StoreError> {
        let conn = self.lock()?;
        conn.execute(
            "DELETE FROM exercise_progression WHERE exercise_id = ?1;",
            [exercise_id],
        )?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const BENCH: &str = "Barbell_Bench_Press_-_Medium_Grip";

    fn settings(rep_min: u32, rep_max: u32, step_grams: u32) -> ProgressionSettings {
        ProgressionSettings {
            rep_min,
            rep_max,
            step_grams,
        }
    }

    #[test]
    fn no_row_means_defaults() {
        let store = RiseStore::open_in_memory().expect("open");
        assert_eq!(
            store
                .get_progression_settings(BENCH.to_string())
                .expect("get"),
            None
        );
    }

    #[test]
    fn settings_can_be_saved_changed_and_cleared() {
        let store = RiseStore::open_in_memory().expect("open");
        store
            .set_progression_settings(BENCH.to_string(), settings(6, 10, 2_500))
            .expect("set");
        assert_eq!(
            store
                .get_progression_settings(BENCH.to_string())
                .expect("get"),
            Some(settings(6, 10, 2_500))
        );
        // Saving again replaces the row instead of failing
        store
            .set_progression_settings(BENCH.to_string(), settings(8, 12, 1_250))
            .expect("replace");
        assert_eq!(
            store
                .get_progression_settings(BENCH.to_string())
                .expect("get"),
            Some(settings(8, 12, 1_250))
        );
        store
            .clear_progression_settings(BENCH.to_string())
            .expect("clear");
        assert_eq!(
            store
                .get_progression_settings(BENCH.to_string())
                .expect("get"),
            None
        );
    }

    #[test]
    fn bad_ranges_and_steps_are_refused() {
        let store = RiseStore::open_in_memory().expect("open");
        for bad in [
            settings(0, 10, 2_500),
            settings(12, 8, 2_500),
            settings(8, 101, 2_500),
            settings(8, 12, 0),
            settings(8, 12, 200_000),
        ] {
            assert!(
                store
                    .set_progression_settings(BENCH.to_string(), bad)
                    .is_err(),
                "{bad:?} should be refused"
            );
        }
    }

    #[test]
    fn an_unknown_exercise_is_refused() {
        let store = RiseStore::open_in_memory().expect("open");
        assert!(
            store
                .set_progression_settings("nope".to_string(), settings(8, 12, 2_500))
                .is_err()
        );
    }
}
