// Consistency: a weekly goal ("train 3 days a week") and the streak of weeks that met it.
//
// A pure rule over the days you trained. The goal itself lives in the app settings; Kotlin
// passes it in, so nothing here is stored.

use crate::db::{RiseStore, StoreError};
use crate::stats::week_index;
use std::collections::HashMap;

pub const MAX_GOAL_DAYS: u32 = 7;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct StreakInfo {
    pub goal_days: u32,
    // Days trained in the current week (Monday to Sunday)
    pub days_this_week: u32,
    pub this_week_met: bool,
    // Weeks in a row that met the goal. The current week counts once it is met; while it is
    // still in progress it neither adds to the streak nor breaks it.
    pub current_weeks: u32,
    pub best_weeks: u32,
}

// `active_days`: days trained, as "days since 1970-01-01" in the user's time zone (repeats and
// any order are fine). `today`: the same kind of number. A goal of 0 means "no goal".
pub fn weekly_streak(active_days: &[i64], today: i64, goal_days: u32) -> StreakInfo {
    let goal = goal_days.min(MAX_GOAL_DAYS);

    // Distinct days per week
    let mut distinct: Vec<i64> = active_days.to_vec();
    distinct.sort_unstable();
    distinct.dedup();
    let mut per_week: HashMap<i64, u32> = HashMap::new();
    for day in &distinct {
        *per_week.entry(week_index(*day)).or_insert(0) += 1;
    }

    let this_week = week_index(today);
    let days_this_week = per_week.get(&this_week).copied().unwrap_or(0);
    let met = |week: i64| goal > 0 && per_week.get(&week).copied().unwrap_or(0) >= goal;
    let this_week_met = met(this_week);

    // Walk back from this week (or last week, if this one is still in progress)
    let mut week = if this_week_met {
        this_week
    } else {
        this_week - 1
    };
    let mut current_weeks = 0;
    while met(week) {
        current_weeks += 1;
        week -= 1;
    }

    // The longest run of met weeks anywhere in the history
    let mut best_weeks = 0;
    if let Some(first_week) = per_week.keys().min().copied() {
        let mut run = 0;
        for week in first_week..=this_week {
            if met(week) {
                run += 1;
                best_weeks = best_weeks.max(run);
            } else {
                run = 0;
            }
        }
    }

    StreakInfo {
        goal_days: goal,
        days_this_week,
        this_week_met,
        current_weeks,
        best_weeks,
    }
}

#[uniffi::export]
impl RiseStore {
    // The streak for a weekly goal. `now`: current time (epoch seconds).
    pub fn streak(
        &self,
        goal_days: u32,
        now: i64,
        tz_offset_seconds: i32,
    ) -> Result<StreakInfo, StoreError> {
        let summary = self.home_summary(0, tz_offset_seconds)?;
        let today = (now + i64::from(tz_offset_seconds)).div_euclid(86_400);
        Ok(weekly_streak(&summary.active_days, today, goal_days))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    // Day 4 (1970-01-05) was a Monday; these helpers make the weeks easy to read
    const MONDAY: i64 = 4;
    fn week(n: i64) -> i64 {
        MONDAY + 7 * n
    }

    #[test]
    fn no_history_means_no_streak() {
        let s = weekly_streak(&[], week(5), 3);
        assert_eq!(
            (
                s.current_weeks,
                s.best_weeks,
                s.days_this_week,
                s.this_week_met
            ),
            (0, 0, 0, false)
        );
    }

    #[test]
    fn a_week_meets_the_goal_with_enough_different_days() {
        // Two workouts on the same day count as one day
        let days = [week(2), week(2), week(2) + 2, week(2) + 4];
        let s = weekly_streak(&days, week(2) + 5, 3);
        assert_eq!(s.days_this_week, 3);
        assert!(s.this_week_met);
        assert_eq!(s.current_weeks, 1);
    }

    #[test]
    fn consecutive_weeks_build_a_streak() {
        // Weeks 1, 2 and 3 all have 2 days; today is in week 3
        let days = [
            week(1),
            week(1) + 1,
            week(2),
            week(2) + 3,
            week(3),
            week(3) + 2,
        ];
        let s = weekly_streak(&days, week(3) + 3, 2);
        assert_eq!((s.current_weeks, s.best_weeks), (3, 3));
    }

    #[test]
    fn a_week_still_in_progress_does_not_break_the_streak() {
        // Weeks 1 and 2 met the goal of 2; this week (3) has only 1 day so far
        let days = [week(1), week(1) + 1, week(2), week(2) + 1, week(3)];
        let s = weekly_streak(&days, week(3) + 1, 2);
        assert!(!s.this_week_met);
        assert_eq!(s.days_this_week, 1);
        assert_eq!(s.current_weeks, 2);
    }

    #[test]
    fn a_missed_week_resets_the_current_streak_but_not_the_best() {
        // Weeks 0, 1, 2 met; week 3 missed entirely; week 4 met; today in week 5 (empty so far)
        let mut days = Vec::new();
        for w in [0, 1, 2, 4] {
            days.push(week(w));
            days.push(week(w) + 1);
        }
        let s = weekly_streak(&days, week(5), 2);
        assert_eq!(s.current_weeks, 1);
        assert_eq!(s.best_weeks, 3);
    }

    #[test]
    fn a_gap_before_last_week_leaves_no_current_streak() {
        let days = [week(1), week(1) + 1];
        let s = weekly_streak(&days, week(4), 2);
        assert_eq!((s.current_weeks, s.best_weeks), (0, 1));
    }

    #[test]
    fn the_week_runs_monday_to_sunday() {
        // Sunday (week 1's last day) and the next Monday are different weeks
        let days = [week(1) + 6, week(2)];
        let s = weekly_streak(&days, week(2), 2);
        assert_eq!(s.days_this_week, 1);
        assert!(!s.this_week_met);
    }

    #[test]
    fn no_goal_means_no_streak_and_a_huge_goal_is_capped_at_seven() {
        let days = [week(0), week(0) + 1];
        assert_eq!(weekly_streak(&days, week(0) + 2, 0).current_weeks, 0);
        let all_week: Vec<i64> = (0..7).map(|d| week(0) + d).collect();
        let s = weekly_streak(&all_week, week(0) + 6, 99);
        assert_eq!(s.goal_days, 7);
        assert_eq!(s.current_weeks, 1);
    }

    #[test]
    fn the_store_reads_the_days_from_finished_workouts() {
        let store = RiseStore::open_in_memory().expect("open");
        // Two finished workouts with a confirmed set, on two days of the same week
        for day in [week(10), week(10) + 2] {
            let start = day * 86_400 + 3_600;
            let id = store
                .start_workout("W".to_string(), None, start)
                .expect("start");
            let we = store
                .add_workout_exercise(id, "Crunches".to_string())
                .expect("exercise");
            store
                .add_set(
                    we,
                    crate::model::SetType::Normal,
                    crate::model::SetValue::RepsOnly { reps: 10 },
                    None,
                    start + 10,
                )
                .expect("set");
            store.finish_workout(id, start + 3_600).expect("finish");
        }
        let now = (week(10) + 3) * 86_400 + 7_200;
        let s = store.streak(2, now, 0).expect("streak");
        assert_eq!((s.days_this_week, s.current_weeks), (2, 1));
    }
}
