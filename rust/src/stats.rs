use crate::db::{COUNTED_REPS_SQL, RiseStore, StoreError, get_exercise, get_log_type};
use crate::model::Muscle;
use crate::progress::{
    BrokenRecord, ExerciseRecords, PerformedSet, SessionSummary, broken_records, records, sessions,
};
use crate::rules::LogType;
use rusqlite::{Connection, OptionalExtension, params};
use std::collections::HashMap;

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

// ---------------------------------------------------------------------------- Stats tab

// One week (Monday to Sunday) of training
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct WeekBucket {
    // The Monday of the week, as "days since 1970-01-01" in the user's time zone
    pub week_start_day: i64,
    pub workouts: u32,
    pub sets: u32,
    // Weight x reps of the working sets. Exercises without weight add sets, not kilos.
    pub volume_kg: u32,
}

// How much a routine (or a free workout name) was used
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RoutineUsage {
    pub name: String,
    pub workouts: u32,
    pub sets: u32,
}

// One of the exercises you do most, with its all-time records
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TopLift {
    pub exercise_id: String,
    pub name: String,
    pub log_type: LogType,
    // True for the exercise done per side: the two ways of doing it are listed apart, because
    // their numbers cannot be compared
    pub per_side: bool,
    // Workouts in the period where it was done
    pub sessions: u32,
    pub records: ExerciseRecords,
}

// Everything the Stats tab shows for one period
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct StatsOverview {
    pub workouts: u32,
    pub sets: u32,
    pub total_seconds: u32,
    pub volume_kg: u32,
    pub active_days: Vec<i64>,
    // Oldest first, empty weeks included, at most the last 52
    pub weeks: Vec<WeekBucket>,
    pub muscles: Vec<MuscleSets>,
    pub routines: Vec<RoutineUsage>,
    pub top_lifts: Vec<TopLift>,
}

// The history of one exercise: records and every workout where it was done
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ExerciseProgress {
    pub records: ExerciseRecords,
    // Newest first
    pub sessions: Vec<SessionSummary>,
}

// The ways an exercise was done: reps together, per side, or both (each with its own numbers)
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ExerciseModes {
    pub together: bool,
    pub per_side: bool,
    // The way it was done the last time (false when it was never done)
    pub last_per_side: bool,
}

const MAX_WEEKS: i64 = 52;
const TOP_LIFTS: u32 = 8;

// Weeks start on Monday. 1970-01-01 was a Thursday, so day 0 is 3 days after a Monday.
pub fn week_index(day: i64) -> i64 {
    (day + 3).div_euclid(7)
}

pub fn week_start(week: i64) -> i64 {
    week * 7 - 3
}

fn day_of(epoch_seconds: i64, tz_offset_seconds: i32) -> i64 {
    (epoch_seconds + i64::from(tz_offset_seconds)).div_euclid(SECONDS_PER_DAY)
}

// Every confirmed set of one exercise, oldest first (warm-ups included, marked)
fn performed_sets(
    conn: &Connection,
    exercise_id: &str,
    per_side: bool,
) -> Result<Vec<PerformedSet>, rusqlite::Error> {
    performed_sets_except(conn, exercise_id, per_side, None)
}

// Same, but leaving out one set (used to see the records as they were before that set).
// Only the sets done in one way (per side, or together) are read: 15 reps per side and 30
// reps together are not the same work, so they never compete for a record.
fn performed_sets_except(
    conn: &Connection,
    exercise_id: &str,
    per_side: bool,
    except_set_id: Option<i64>,
) -> Result<Vec<PerformedSet>, rusqlite::Error> {
    // A set counted per side counts as its weaker side (see COUNTED_REPS_SQL)
    let mut stmt = conn.prepare(&format!(
        "SELECT w.id, w.started_at, s.set_type, s.weight_grams, {COUNTED_REPS_SQL},
                s.duration_seconds
         FROM set_entry s
         JOIN workout_exercise we ON we.id = s.workout_exercise_id
         JOIN workout w ON w.id = we.workout_id
         WHERE we.exercise_id = ?1 AND s.confirmed = 1 AND we.per_side = ?3
           AND (?2 IS NULL OR s.id != ?2)
         ORDER BY w.started_at, w.id, we.position, s.position, s.id;"
    ))?;
    stmt.query_map(params![exercise_id, except_set_id, per_side], |row| {
        Ok(PerformedSet {
            workout_id: row.get(0)?,
            performed_at: row.get(1)?,
            warm_up: row.get::<_, String>(2)? == "WarmUp",
            weight_grams: row.get(3)?,
            reps: row.get(4)?,
            duration_seconds: row.get(5)?,
        })
    })?
    .collect()
}

#[uniffi::export]
impl RiseStore {
    // Records and history of one exercise done one way (per side, or reps together). Worked
    // out from the sets every time, so they are right after any edit or delete.
    pub fn exercise_progress(
        &self,
        exercise_id: String,
        per_side: bool,
    ) -> Result<ExerciseProgress, StoreError> {
        let conn = self.lock()?;
        let sets = performed_sets(&conn, &exercise_id, per_side)?;
        Ok(ExerciseProgress {
            records: records(&sets),
            sessions: sessions(&sets),
        })
    }

    // Which ways this exercise was done, so a page can show each one's numbers apart
    pub fn exercise_modes(&self, exercise_id: String) -> Result<ExerciseModes, StoreError> {
        let conn = self.lock()?;
        let mut stmt = conn.prepare(
            "SELECT we.per_side, MAX(w.started_at)
             FROM set_entry s
             JOIN workout_exercise we ON we.id = s.workout_exercise_id
             JOIN workout w ON w.id = we.workout_id
             WHERE we.exercise_id = ?1 AND s.confirmed = 1
             GROUP BY we.per_side;",
        )?;
        let rows = stmt
            .query_map([&exercise_id], |row| {
                Ok((row.get::<_, bool>(0)?, row.get::<_, i64>(1)?))
            })?
            .collect::<Result<Vec<_>, _>>()?;
        Ok(ExerciseModes {
            together: rows.iter().any(|(side, _)| !side),
            per_side: rows.iter().any(|(side, _)| *side),
            last_per_side: rows
                .iter()
                .max_by_key(|(_, at)| *at)
                .is_some_and(|(side, _)| *side),
        })
    }

    // Deletes everything logged for one exercise done one way (per side, or reps together), for
    // numbers that were logged wrong. The entries and their sets go (the foreign keys cascade),
    // so records, charts, "last time" and the history are worked out again without them. The
    // other way, the exercise itself, its rep range and the workout that is running now stay.
    // Returns how many sets were deleted.
    pub fn delete_exercise_history(
        &self,
        exercise_id: String,
        per_side: bool,
    ) -> Result<u32, StoreError> {
        let mut conn = self.lock()?;
        let tx = conn.transaction()?;
        let sets: u32 = tx.query_row(
            "SELECT COUNT(*) FROM set_entry s
             JOIN workout_exercise we ON we.id = s.workout_exercise_id
             JOIN workout w ON w.id = we.workout_id
             WHERE we.exercise_id = ?1 AND we.per_side = ?2 AND w.finished_at IS NOT NULL;",
            params![exercise_id, per_side],
            |row| row.get(0),
        )?;
        tx.execute(
            "DELETE FROM workout_exercise
             WHERE exercise_id = ?1 AND per_side = ?2
               AND workout_id IN (SELECT id FROM workout WHERE finished_at IS NOT NULL);",
            params![exercise_id, per_side],
        )?;
        tx.commit()?;
        Ok(sets)
    }

    // Which records this set broke, for the "New PR!" notice. Empty for a warm-up, a set
    // that is not confirmed yet, or the first time you do the exercise THAT WAY (per side or
    // together: changing the way is not a record).
    pub fn set_new_records(&self, set_id: i64) -> Result<Vec<BrokenRecord>, StoreError> {
        let conn = self.lock()?;
        let row = conn
            .query_row(
                "SELECT we.exercise_id, s.set_type, s.confirmed, we.per_side
                 FROM set_entry s JOIN workout_exercise we ON we.id = s.workout_exercise_id
                 WHERE s.id = ?1;",
                [set_id],
                |row| {
                    Ok((
                        row.get::<_, String>(0)?,
                        row.get::<_, String>(1)?,
                        row.get::<_, bool>(2)?,
                        row.get::<_, bool>(3)?,
                    ))
                },
            )
            .optional()?;
        let Some((exercise_id, set_type, confirmed, per_side)) = row else {
            return Ok(Vec::new());
        };
        if set_type == "WarmUp" || !confirmed {
            return Ok(Vec::new());
        }
        let before = records(&performed_sets_except(
            &conn,
            &exercise_id,
            per_side,
            Some(set_id),
        )?);
        let after = records(&performed_sets(&conn, &exercise_id, per_side)?);
        Ok(broken_records(&before, &after))
    }

    // The Stats tab. `since`: start of the period (0 = all time). `now`: the current time,
    // to know which week is "this week". `language`: for the exercise names.
    pub fn stats_overview(
        &self,
        since: i64,
        now: i64,
        tz_offset_seconds: i32,
        language: String,
    ) -> Result<StatsOverview, StoreError> {
        // The common part is the same as the Home summary (it locks by itself, so first)
        let base = self.home_summary(since, tz_offset_seconds)?;
        let conn = self.lock()?;

        // Counted workouts: id, start, routine name (or the workout's own name)
        let mut stmt = conn.prepare(&format!(
            "SELECT w.id, w.started_at, COALESCE(t.name, w.name)
             FROM workout w LEFT JOIN template t ON t.id = w.template_id
             WHERE {COUNTED_WORKOUT}
             ORDER BY w.started_at;"
        ))?;
        let workouts = stmt
            .query_map(params![since], |row| {
                Ok((
                    row.get::<_, i64>(0)?,
                    row.get::<_, i64>(1)?,
                    row.get::<_, String>(2)?,
                ))
            })?
            .collect::<Result<Vec<_>, _>>()?;

        // Their working sets: workout, weight, reps
        let mut stmt = conn.prepare(&format!(
            "SELECT w.id, s.weight_grams, {COUNTED_REPS_SQL}
             FROM set_entry s
             JOIN workout_exercise we ON we.id = s.workout_exercise_id
             JOIN workout w ON w.id = we.workout_id
             WHERE {COUNTED_WORKOUT} AND s.confirmed = 1 AND s.set_type = 'Normal';"
        ))?;
        let sets = stmt
            .query_map(params![since], |row| {
                Ok((
                    row.get::<_, i64>(0)?,
                    row.get::<_, Option<u32>>(1)?,
                    row.get::<_, Option<u32>>(2)?,
                ))
            })?
            .collect::<Result<Vec<_>, _>>()?;

        // Per workout: how many sets and how many grams
        let mut per_workout: HashMap<i64, (u32, u64)> = HashMap::new();
        for (workout_id, weight, reps) in &sets {
            let entry = per_workout.entry(*workout_id).or_insert((0, 0));
            entry.0 += 1;
            entry.1 += u64::from(weight.unwrap_or(0)) * u64::from(reps.unwrap_or(0));
        }
        let volume_grams: u64 = per_workout.values().map(|(_, grams)| grams).sum();

        // Weeks: from the start of the period (or the first workout) to this week
        let today = day_of(now, tz_offset_seconds);
        let first_day = if since > 0 {
            day_of(since, tz_offset_seconds)
        } else {
            workouts
                .first()
                .map(|(_, start, _)| day_of(*start, tz_offset_seconds))
                .unwrap_or(today)
        };
        let last_week = week_index(today);
        let first_week = week_index(first_day).max(last_week - (MAX_WEEKS - 1));
        let mut weeks: Vec<WeekBucket> = (first_week..=last_week)
            .map(|week| WeekBucket {
                week_start_day: week_start(week),
                workouts: 0,
                sets: 0,
                volume_kg: 0,
            })
            .collect();
        for (id, start, _) in &workouts {
            let week = week_index(day_of(*start, tz_offset_seconds));
            if week < first_week || week > last_week {
                continue;
            }
            let bucket = &mut weeks[(week - first_week) as usize];
            let (set_count, grams) = per_workout.get(id).copied().unwrap_or((0, 0));
            bucket.workouts += 1;
            bucket.sets += set_count;
            bucket.volume_kg += (grams / 1000) as u32;
        }

        // Routines, most used first
        let mut routines: Vec<RoutineUsage> = Vec::new();
        for (id, _, name) in &workouts {
            let set_count = per_workout.get(id).map(|(count, _)| *count).unwrap_or(0);
            match routines.iter_mut().find(|r| &r.name == name) {
                Some(routine) => {
                    routine.workouts += 1;
                    routine.sets += set_count;
                }
                None => routines.push(RoutineUsage {
                    name: name.clone(),
                    workouts: 1,
                    sets: set_count,
                }),
            }
        }
        routines.sort_by(|a, b| b.workouts.cmp(&a.workouts).then(a.name.cmp(&b.name)));

        // The exercises done in most workouts of the period, with their all-time records. An
        // exercise done both per side and together is two entries: their numbers differ.
        let mut stmt = conn.prepare(&format!(
            "SELECT we.exercise_id, we.per_side, COUNT(DISTINCT w.id) AS times
             FROM set_entry s
             JOIN workout_exercise we ON we.id = s.workout_exercise_id
             JOIN workout w ON w.id = we.workout_id
             WHERE {COUNTED_WORKOUT} AND s.confirmed = 1 AND s.set_type = 'Normal'
             GROUP BY we.exercise_id, we.per_side
             ORDER BY times DESC, we.exercise_id ASC, we.per_side ASC
             LIMIT {TOP_LIFTS};"
        ))?;
        let frequent = stmt
            .query_map(params![since], |row| {
                Ok((
                    row.get::<_, String>(0)?,
                    row.get::<_, bool>(1)?,
                    row.get::<_, u32>(2)?,
                ))
            })?
            .collect::<Result<Vec<_>, _>>()?;
        let mut top_lifts = Vec::new();
        for (exercise_id, per_side, times) in frequent {
            let all_sets = performed_sets(&conn, &exercise_id, per_side)?;
            top_lifts.push(TopLift {
                name: get_exercise(&conn, &exercise_id, &language)?.name,
                log_type: get_log_type(&conn, &exercise_id)?,
                per_side,
                sessions: times,
                records: records(&all_sets),
                exercise_id,
            });
        }

        Ok(StatsOverview {
            workouts: base.workouts,
            sets: base.sets,
            total_seconds: base.total_seconds,
            volume_kg: (volume_grams / 1000).min(u64::from(u32::MAX)) as u32,
            active_days: base.active_days,
            weeks,
            muscles: base.muscles,
            routines,
            top_lifts,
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
                .add_set(we, *set_type, reps(10), None, start + 10)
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

    // A finished workout called "Push" with bench press sets of `kg` for each number of reps
    fn lifted(store: &RiseStore, start: i64, kg: u32, reps_list: &[u32]) -> (i64, Vec<i64>) {
        let id = store
            .start_workout("Push".to_string(), None, start)
            .expect("start");
        let we = store
            .add_workout_exercise(id, BENCH.to_string())
            .expect("exercise");
        let sets = reps_list
            .iter()
            .map(|r| {
                let value = SetValue::WeightReps {
                    weight_grams: kg * 1000,
                    reps: *r,
                };
                store
                    .add_set(we, SetType::Normal, value, None, start + 10)
                    .expect("set")
            })
            .collect();
        store.finish_workout(id, start + 3_600).expect("finish");
        (id, sets)
    }

    #[test]
    fn weeks_start_on_monday() {
        // Day 0 (1970-01-01) was a Thursday, so its week started 3 days before
        assert_eq!(week_start(week_index(0)), -3);
        // Day 4 was a Monday, day 10 the Sunday after it, day 11 the next Monday
        assert_eq!(week_start(week_index(4)), 4);
        assert_eq!(week_index(10), week_index(4));
        assert_ne!(week_index(11), week_index(10));
    }

    #[test]
    fn overview_buckets_weeks_volume_routines_and_top_lifts() {
        let store = RiseStore::open_in_memory().expect("open");
        let day = SECONDS_PER_DAY;
        // Day 101 is a Sunday and day 102 the next Monday: two different weeks
        lifted(&store, 101 * day + 3_600, 100, &[5, 5]); // 1000 kg
        lifted(&store, 102 * day + 3_600, 60, &[10]); // 600 kg

        let overview = store
            .stats_overview(95 * day, 102 * day + 50_000, 0, "en".to_string())
            .expect("overview");
        assert_eq!(overview.workouts, 2);
        assert_eq!(overview.volume_kg, 1_600);
        // From day 95 (a Monday) to day 102: two weeks, both with one workout
        assert_eq!(overview.weeks.len(), 2);
        assert_eq!(overview.weeks[0].week_start_day, 95);
        assert_eq!(
            (
                overview.weeks[0].workouts,
                overview.weeks[0].sets,
                overview.weeks[0].volume_kg
            ),
            (1, 2, 1_000)
        );
        assert_eq!(
            (overview.weeks[1].workouts, overview.weeks[1].volume_kg),
            (1, 600)
        );
        assert_eq!(
            overview.routines,
            vec![RoutineUsage {
                name: "Push".to_string(),
                workouts: 2,
                sets: 3
            }]
        );
        assert_eq!(overview.top_lifts.len(), 1);
        let bench = &overview.top_lifts[0];
        assert_eq!(bench.sessions, 2);
        assert_eq!(
            bench.records.heaviest.as_ref().map(|h| h.value),
            Some(100_000)
        );
    }

    #[test]
    fn progress_follows_deletes() {
        let store = RiseStore::open_in_memory().expect("open");
        lifted(&store, 1_000, 80, &[5]);
        let (_, sets) = lifted(&store, 100_000, 90, &[3]);

        let progress = store
            .exercise_progress(BENCH.to_string(), false)
            .expect("progress");
        assert_eq!(
            progress.records.heaviest.as_ref().map(|h| h.value),
            Some(90_000)
        );
        assert_eq!(progress.sessions.len(), 2);

        // Without the 90 kg set, 80 kg is the record again and that workout has no sets
        store.delete_set(sets[0]).expect("delete");
        let progress = store
            .exercise_progress(BENCH.to_string(), false)
            .expect("progress");
        assert_eq!(progress.records.heaviest.map(|h| h.value), Some(80_000));
        assert_eq!(progress.sessions.len(), 1);
    }

    #[test]
    fn a_set_that_beats_the_history_is_a_new_record() {
        use crate::progress::RecordKind;
        let store = RiseStore::open_in_memory().expect("open");
        let (_, first) = lifted(&store, 1_000, 80, &[5]);
        // The very first set of an exercise is not a "new PR"
        assert!(store.set_new_records(first[0]).expect("first").is_empty());

        let (_, heavier) = lifted(&store, 100_000, 90, &[5]);
        let broken = store.set_new_records(heavier[0]).expect("heavier");
        assert!(
            broken
                .iter()
                .any(|b| b.kind == RecordKind::Weight && b.value == 90_000)
        );

        // Same weight again: a tie is not a record
        let (_, again) = lifted(&store, 200_000, 90, &[5]);
        assert!(store.set_new_records(again[0]).expect("tie").is_empty());
    }

    #[test]
    fn warm_ups_and_unknown_sets_are_never_records() {
        let store = RiseStore::open_in_memory().expect("open");
        lifted(&store, 1_000, 80, &[5]);
        let id = store
            .start_workout("W".to_string(), None, 100_000)
            .expect("start");
        let we = store
            .add_workout_exercise(id, BENCH.to_string())
            .expect("exercise");
        let warm = store
            .add_set(
                we,
                SetType::WarmUp,
                SetValue::WeightReps {
                    weight_grams: 200_000,
                    reps: 5,
                },
                None,
                100_010,
            )
            .expect("warm-up");
        assert!(store.set_new_records(warm).expect("warm").is_empty());
        assert!(store.set_new_records(99_999).expect("unknown").is_empty());
    }

    #[test]
    fn an_empty_database_gives_an_empty_overview() {
        let store = RiseStore::open_in_memory().expect("open");
        let overview = store
            .stats_overview(0, 10 * SECONDS_PER_DAY, 0, "en".to_string())
            .expect("overview");
        assert_eq!(overview.workouts, 0);
        assert_eq!(overview.volume_kg, 0);
        // Only this week, with nothing in it
        assert_eq!(overview.weeks.len(), 1);
        assert!(overview.top_lifts.is_empty());
        assert!(overview.routines.is_empty());
    }
}
