use crate::db::{RiseStore, StoreError};
use crate::model::Muscle;
use rusqlite::params;

// How many working sets (warm-ups excluded) hit one muscle group
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct MuscleSets {
    pub muscle: Muscle,
    pub sets: u32,
}

// A small summary for the Home screen. The Stats tab will show the long version.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct HomeSummary {
    // Finished workouts in the period (an empty workout with nothing confirmed does not count)
    pub workouts: u32,
    // Confirmed working sets (warm-ups excluded)
    pub sets: u32,
    // Sum of the duration of those workouts
    pub total_seconds: u32,
    // Days with at least one workout, as "days since 1970-01-01" in the user's time zone,
    // oldest first, no repeats
    pub active_days: Vec<i64>,
    // Working sets by the main muscle of each exercise, most worked first
    pub muscles: Vec<MuscleSets>,
}

const SECONDS_PER_DAY: i64 = 86_400;

// A workout counts only if it is finished and has at least one confirmed set
const COUNTED_WORKOUT: &str = "w.finished_at IS NOT NULL
     AND w.started_at >= ?1
     AND EXISTS (
         SELECT 1 FROM set_entry s2
         JOIN workout_exercise we2 ON we2.id = s2.workout_exercise_id
         WHERE we2.workout_id = w.id AND s2.confirmed = 1
     )";

#[uniffi::export]
impl RiseStore {
    // `since`: start of the period (epoch seconds). `tz_offset_seconds`: how far the user's
    // time zone is from UTC, so that "a day" means a day on the user's clock.
    pub fn home_summary(
        &self,
        since: i64,
        tz_offset_seconds: i32,
    ) -> Result<HomeSummary, StoreError> {
        let conn = self.lock()?;

        // Workouts: count, duration and the days they happened on
        let mut stmt = conn.prepare(&format!(
            "SELECT w.started_at, w.finished_at FROM workout w WHERE {COUNTED_WORKOUT};"
        ))?;
        let rows = stmt
            .query_map(params![since], |row| {
                Ok((row.get::<_, i64>(0)?, row.get::<_, i64>(1)?))
            })?
            .collect::<Result<Vec<_>, _>>()?;

        let workouts = rows.len() as u32;
        let total_seconds = rows
            .iter()
            .map(|(start, end)| (end - start).max(0))
            .sum::<i64>()
            .min(u32::MAX as i64) as u32;
        let mut active_days: Vec<i64> = rows
            .iter()
            .map(|(start, _)| (start + tz_offset_seconds as i64).div_euclid(SECONDS_PER_DAY))
            .collect();
        active_days.sort_unstable();
        active_days.dedup();

        // Working sets, grouped by the first primary muscle of the exercise
        let mut stmt = conn.prepare(&format!(
            "SELECT json_extract(e.primary_muscles, '$[0]') AS muscle, COUNT(*) AS sets
             FROM set_entry s
             JOIN workout_exercise we ON we.id = s.workout_exercise_id
             JOIN workout w ON w.id = we.workout_id
             JOIN exercise e ON e.id = we.exercise_id
             WHERE {COUNTED_WORKOUT}
               AND s.confirmed = 1
               AND s.set_type = 'Normal'
             GROUP BY muscle
             ORDER BY sets DESC, muscle ASC;"
        ))?;
        let counted = stmt
            .query_map(params![since], |row| {
                Ok((row.get::<_, Option<String>>(0)?, row.get::<_, u32>(1)?))
            })?
            .collect::<Result<Vec<_>, _>>()?;

        let sets = counted.iter().map(|(_, count)| count).sum();
        let muscles = counted
            .into_iter()
            .filter_map(|(name, sets)| {
                // The database keeps the catalogue text ("lower back"); turn it into the enum
                let name = name?;
                let muscle = serde_json::from_str::<Muscle>(&format!("\"{name}\"")).ok()?;
                Some(MuscleSets { muscle, sets })
            })
            .collect();

        Ok(HomeSummary {
            workouts,
            sets,
            total_seconds,
            active_days,
            muscles,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::{SetType, SetValue};

    const BENCH: &str = "Barbell_Bench_Press_-_Medium_Grip"; // chest
    const CRUNCHES: &str = "Crunches"; // abdominals

    fn reps(n: u32) -> SetValue {
        SetValue::RepsOnly { reps: n }
    }

    // A finished workout with the given sets: (exercise, type, confirmed)
    fn workout(store: &RiseStore, start: i64, sets: &[(&str, SetType, bool)]) -> i64 {
        let id = store
            .start_workout("W".to_string(), None, start)
            .expect("start");
        for (exercise, set_type, confirmed) in sets {
            let we = store
                .add_workout_exercise(id, exercise.to_string())
                .expect("exercise");
            let set = store
                .add_set(we, *set_type, reps(10), start + 10)
                .expect("set");
            if !confirmed {
                // Make it look like a copied, never confirmed set
                let conn = store.lock().expect("lock");
                conn.execute("UPDATE set_entry SET confirmed = 0 WHERE id = ?1;", [set])
                    .expect("update");
            }
        }
        store.finish_workout(id, start + 3_600).expect("finish");
        id
    }

    #[test]
    fn summary_counts_days_sets_and_muscles() {
        let store = RiseStore::open_in_memory().expect("open");
        let day = SECONDS_PER_DAY;
        let base = 100 * day; // some day far from 1970

        // Day 100: two workouts. Day 102: one. Day 90: too old for the period.
        workout(
            &store,
            base + 3_600,
            &[
                (BENCH, SetType::Normal, true),
                (BENCH, SetType::Normal, true),
            ],
        );
        workout(
            &store,
            base + 40_000,
            &[
                (CRUNCHES, SetType::Normal, true),
                (CRUNCHES, SetType::WarmUp, true),
            ],
        );
        workout(&store, base + 2 * day, &[(BENCH, SetType::Normal, true)]);
        workout(&store, base - 10 * day, &[(BENCH, SetType::Normal, true)]);
        // A copied workout where nothing was confirmed does not count
        workout(&store, base + 3 * day, &[(BENCH, SetType::Normal, false)]);

        let summary = store.home_summary(base - 5 * day, 0).expect("summary");
        assert_eq!(summary.workouts, 3);
        assert_eq!(summary.active_days, vec![100, 102]);
        assert_eq!(summary.total_seconds, 3 * 3_600);
        // 2 + 1 chest sets and 1 abs set; the warm-up and the old workout are left out
        assert_eq!(summary.sets, 4);
        assert_eq!(
            summary.muscles,
            vec![
                MuscleSets {
                    muscle: Muscle::Chest,
                    sets: 3
                },
                MuscleSets {
                    muscle: Muscle::Abdominals,
                    sets: 1
                },
            ]
        );
    }

    #[test]
    fn a_day_follows_the_users_time_zone() {
        let store = RiseStore::open_in_memory().expect("open");
        let day = SECONDS_PER_DAY;
        // 23:30 UTC on day 100 is already day 101 for someone at UTC+1
        workout(
            &store,
            100 * day + 23 * 3_600 + 1_800,
            &[(BENCH, SetType::Normal, true)],
        );
        assert_eq!(
            store.home_summary(0, 0).expect("utc").active_days,
            vec![100]
        );
        assert_eq!(
            store.home_summary(0, 3_600).expect("utc+1").active_days,
            vec![101]
        );
        // And before UTC midnight for someone behind it
        assert_eq!(
            store
                .home_summary(0, -3 * 3_600)
                .expect("utc-3")
                .active_days,
            vec![100]
        );
    }

    #[test]
    fn an_empty_database_gives_an_empty_summary() {
        let store = RiseStore::open_in_memory().expect("open");
        let summary = store.home_summary(0, 0).expect("summary");
        assert_eq!(summary.workouts, 0);
        assert_eq!(summary.sets, 0);
        assert!(summary.active_days.is_empty());
        assert!(summary.muscles.is_empty());
    }
}
