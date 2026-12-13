// The "smart" rules: records (PRs), estimated one-rep max and the history of an exercise.
//
// Everything here is a PURE function: it receives the sets and returns numbers. It never
// reads or writes the database. That is why records are always right after a set is edited
// or deleted: nothing is stored, they are worked out again from the sets every time.

use crate::rules::LogType;

// One confirmed set of one exercise, as the rules need it
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PerformedSet {
    pub workout_id: i64,
    // When the workout started (Unix seconds): the "date" of the set
    pub performed_at: i64,
    pub warm_up: bool,
    pub weight_grams: Option<u32>,
    pub reps: Option<u32>,
    pub duration_seconds: Option<u32>,
}

// A record and the set that made it. `value` is the number the record is about (grams for
// weight and 1RM, reps for reps, seconds for time); the other fields say what the set was.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SetRecord {
    pub value: u32,
    pub weight_grams: Option<u32>,
    pub reps: Option<u32>,
    pub duration_seconds: Option<u32>,
    pub workout_id: i64,
    pub achieved_at: i64,
}

// "With 60 kg, your best is 8 reps"
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RepsAtWeight {
    pub weight_grams: u32,
    pub reps: u32,
    pub achieved_at: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ExerciseRecords {
    // Heaviest weight lifted (any number of reps)
    pub heaviest: Option<SetRecord>,
    // Best estimated one-rep max (Epley), only from sets of 1 to 12 reps
    pub best_estimated_1rm: Option<SetRecord>,
    // Most reps in one set, for exercises without weight (push-ups, pull-ups)
    pub most_reps: Option<SetRecord>,
    // Longest set, for timed exercises (plank)
    pub longest: Option<SetRecord>,
    // Best reps for each weight used, heaviest first
    pub reps_at_weight: Vec<RepsAtWeight>,
}

// One workout as seen from one exercise: what was done and its best numbers
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SessionSummary {
    pub workout_id: i64,
    pub performed_at: i64,
    // Every confirmed set, warm-ups included (the screen shows them, faded)
    pub sets: Vec<PerformedSet>,
    pub working_sets: u32,
    // Sum of weight x reps of the working sets, in grams (0 without weight)
    pub volume_grams: u64,
    pub top_weight_grams: Option<u32>,
    pub best_estimated_1rm_grams: Option<u32>,
    pub total_reps: u32,
    pub best_seconds: Option<u32>,
}

// Above this, the estimate is too far from reality to show (and it would reward high reps)
pub const MAX_REPS_FOR_1RM: u32 = 12;

// Epley: weight x (1 + reps / 30). One rep IS the one-rep max. None when the set cannot
// give a fair estimate (no weight, no reps, or too many reps).
pub fn estimated_1rm_grams(weight_grams: u32, reps: u32) -> Option<u32> {
    if weight_grams == 0 || reps == 0 || reps > MAX_REPS_FOR_1RM {
        return None;
    }
    if reps == 1 {
        return Some(weight_grams);
    }
    // Integer maths in u64 so it cannot overflow; rounded to the nearest gram
    let estimate = (u64::from(weight_grams) * u64::from(30 + reps) + 15) / 30;
    Some(estimate.min(u64::from(u32::MAX)) as u32)
}

// The item with the biggest key. Items without a key (None) are skipped. On a tie the
// FIRST one wins: a record belongs to whoever reached it first, repeating it is not a new one.
// Generic: it works for any item type T and any key type K that can be compared.
pub fn best_by<T, K: PartialOrd>(
    items: impl IntoIterator<Item = T>,
    key: impl Fn(&T) -> Option<K>,
) -> Option<T> {
    let mut best: Option<(T, K)> = None;
    for item in items {
        let Some(k) = key(&item) else { continue };
        let better = match &best {
            None => true,
            // Strictly greater: an equal value keeps the earlier one
            Some((_, best_key)) => k > *best_key,
        };
        if better {
            best = Some((item, k));
        }
    }
    best.map(|(item, _)| item)
}

fn record_from(set: &PerformedSet, value: u32) -> SetRecord {
    SetRecord {
        value,
        weight_grams: set.weight_grams,
        reps: set.reps,
        duration_seconds: set.duration_seconds,
        workout_id: set.workout_id,
        achieved_at: set.performed_at,
    }
}

// Warm-ups never count for records or volume
fn working(sets: &[PerformedSet]) -> impl Iterator<Item = &PerformedSet> {
    sets.iter().filter(|s| !s.warm_up)
}

// `sets` must be in the order they were done (oldest first), so ties go to the first one
pub fn records(sets: &[PerformedSet]) -> ExerciseRecords {
    // Heaviest: by weight, and with the same weight, more reps is better
    let heaviest = best_by(working(sets), |s| {
        let weight = s.weight_grams.filter(|w| *w > 0)?;
        Some((weight, s.reps.unwrap_or(0)))
    })
    .map(|s| record_from(s, s.weight_grams.unwrap_or(0)));

    let best_estimated_1rm = best_by(working(sets), |s| {
        estimated_1rm_grams(s.weight_grams?, s.reps?)
    })
    .and_then(|s| {
        let value = estimated_1rm_grams(s.weight_grams?, s.reps?)?;
        Some(record_from(s, value))
    });

    // Reps without weight: only sets that have no weight at all
    let most_reps = best_by(working(sets), |s| {
        if s.weight_grams.is_some_and(|w| w > 0) {
            return None;
        }
        s.reps.filter(|r| *r > 0)
    })
    .map(|s| record_from(s, s.reps.unwrap_or(0)));

    let longest = best_by(working(sets), |s| s.duration_seconds.filter(|d| *d > 0))
        .map(|s| record_from(s, s.duration_seconds.unwrap_or(0)));

    // For each weight, the best reps (the first time it was reached)
    let mut reps_at_weight: Vec<RepsAtWeight> = Vec::new();
    for set in working(sets) {
        let (Some(weight), Some(reps)) = (set.weight_grams, set.reps) else {
            continue;
        };
        if weight == 0 || reps == 0 {
            continue;
        }
        match reps_at_weight.iter_mut().find(|r| r.weight_grams == weight) {
            Some(existing) if reps > existing.reps => {
                existing.reps = reps;
                existing.achieved_at = set.performed_at;
            }
            Some(_) => {}
            None => reps_at_weight.push(RepsAtWeight {
                weight_grams: weight,
                reps,
                achieved_at: set.performed_at,
            }),
        }
    }
    reps_at_weight.sort_by_key(|r| std::cmp::Reverse(r.weight_grams));

    ExerciseRecords {
        heaviest,
        best_estimated_1rm,
        most_reps,
        longest,
        reps_at_weight,
    }
}

// Groups the sets by workout. Newest workout first, sets inside in the order done.
pub fn sessions(sets: &[PerformedSet]) -> Vec<SessionSummary> {
    let mut result: Vec<SessionSummary> = Vec::new();
    for set in sets {
        // The sets come grouped by workout, so a new workout id starts a new session
        let same = result
            .last()
            .is_some_and(|s| s.workout_id == set.workout_id);
        if !same {
            result.push(SessionSummary {
                workout_id: set.workout_id,
                performed_at: set.performed_at,
                sets: Vec::new(),
                working_sets: 0,
                volume_grams: 0,
                top_weight_grams: None,
                best_estimated_1rm_grams: None,
                total_reps: 0,
                best_seconds: None,
            });
        }
        if let Some(session) = result.last_mut() {
            session.sets.push(set.clone());
        }
    }

    for session in &mut result {
        let work: Vec<&PerformedSet> = working(&session.sets).collect();
        session.working_sets = work.len() as u32;
        session.volume_grams = work
            .iter()
            .map(|s| u64::from(s.weight_grams.unwrap_or(0)) * u64::from(s.reps.unwrap_or(0)))
            .sum();
        session.top_weight_grams = work
            .iter()
            .filter_map(|s| s.weight_grams)
            .filter(|w| *w > 0)
            .max();
        session.best_estimated_1rm_grams = work
            .iter()
            .filter_map(|s| estimated_1rm_grams(s.weight_grams?, s.reps?))
            .max();
        session.total_reps = work.iter().filter_map(|s| s.reps).sum();
        session.best_seconds = work.iter().filter_map(|s| s.duration_seconds).max();
    }

    result.reverse();
    result
}

// ---------------------------------------------------------------------------- New records
//
// "New PR!" is decided by comparing the records BEFORE a set with the records AFTER it.
// The first time you ever do an exercise nothing counts as a record: everything would be one.

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum RecordKind {
    // Heaviest weight ever lifted
    Weight,
    // Best estimated one-rep max
    OneRepMax,
    // Most reps in one set, for exercises without weight
    Reps,
    // Longest set, for timed exercises
    Time,
}

// A record that was just broken. `value` is grams (Weight, OneRepMax), reps or seconds.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct BrokenRecord {
    pub kind: RecordKind,
    pub value: u32,
    // What it was before, so the screen can say "+2,5 kg"
    pub previous: u32,
}

// Records the `after` set of records beat. Empty when there was no history before.
pub fn broken_records(before: &ExerciseRecords, after: &ExerciseRecords) -> Vec<BrokenRecord> {
    let pairs = [
        (RecordKind::Weight, &before.heaviest, &after.heaviest),
        (
            RecordKind::OneRepMax,
            &before.best_estimated_1rm,
            &after.best_estimated_1rm,
        ),
        (RecordKind::Reps, &before.most_reps, &after.most_reps),
        (RecordKind::Time, &before.longest, &after.longest),
    ];
    pairs
        .into_iter()
        .filter_map(|(kind, old, new)| {
            // No old record: first time, not a "new PR"
            let (old, new) = (old.as_ref()?, new.as_ref()?);
            (new.value > old.value).then_some(BrokenRecord {
                kind,
                value: new.value,
                previous: old.value,
            })
        })
        .collect()
}

// ---------------------------------------------------------------------------- Records over time
//
// The chart on the exercise page: how the best result grew, workout by workout.

// One workout on the records chart
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct RecordPoint {
    pub performed_at: i64,
    // The best value up to and including this workout (grams, reps or seconds). It never goes
    // down, even when this workout was a weaker one.
    pub best_so_far: u32,
    // True when this workout beat every earlier one. The first workout is never a record,
    // the same rule as "New PR!": there was nothing to beat.
    pub is_new_record: bool,
}

// The number of a workout that the records chart follows: the estimated 1RM (or the heaviest
// weight when no set gives a fair estimate) for weighted exercises, the most reps in a set
// for exercises without weight, and the longest set for timed ones. Warm-ups never count.
fn session_best(session: &SessionSummary, log_type: LogType) -> Option<u32> {
    // The mixed kinds follow what matters most in them: the weight with reps, the reps when
    // there is no weight, the time otherwise
    match log_type {
        LogType::WeightReps | LogType::WeightRepsTime => session
            .best_estimated_1rm_grams
            .or(session.top_weight_grams),
        LogType::RepsOnly | LogType::RepsTime => working(&session.sets)
            .filter(|s| s.weight_grams.is_none_or(|w| w == 0))
            .filter_map(|s| s.reps)
            .filter(|r| *r > 0)
            .max(),
        LogType::Time | LogType::WeightTime => session.best_seconds.filter(|s| *s > 0),
    }
}

// `sessions` is as `sessions()` gives it (newest first); the result is oldest first, ready to
// draw left to right. Workouts without a number (only warm-ups, for example) are left out.
#[uniffi::export]
pub fn record_timeline(sessions: Vec<SessionSummary>, log_type: LogType) -> Vec<RecordPoint> {
    let mut points: Vec<RecordPoint> = Vec::new();
    let mut best: Option<u32> = None;
    for session in sessions.iter().rev() {
        let Some(value) = session_best(session, log_type) else {
            continue;
        };
        // Strictly greater: equalling the record is not breaking it
        let is_new_record = best.is_some_and(|b| value > b);
        let best_so_far = best.map_or(value, |b| b.max(value));
        best = Some(best_so_far);
        points.push(RecordPoint {
            performed_at: session.performed_at,
            best_so_far,
            is_new_record,
        });
    }
    points
}

// ---------------------------------------------------------------------------- Double progression
//
// Pick a rep range (for example 8 to 12). Keep the weight and add reps until EVERY working
// set reaches the top of the range; then add one weight step and start again at the bottom.
// This only SUGGESTS: nothing is ever written to the database.

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SuggestionKind {
    // Every set reached the top of the range: go heavier
    AddWeight,
    // Inside the range: same weight, one more rep
    AddReps,
    // A set fell under the range: same weight, try to reach the bottom of it
    Repeat,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ProgressionSuggestion {
    pub kind: SuggestionKind,
    // What to try next time
    pub weight_grams: u32,
    pub target_reps: u32,
    // The facts behind it, so the screen can explain it
    pub last_weight_grams: u32,
    pub last_sets: u32,
    pub last_min_reps: u32,
    pub last_max_reps: u32,
    pub rep_min: u32,
    pub rep_max: u32,
}

// Looks at the working sets done with the heaviest weight of the last session.
// None when there is nothing to base it on (no weighted working sets, or a bad range).
#[uniffi::export]
pub fn suggest_progression(
    last: SessionSummary,
    rep_min: u32,
    rep_max: u32,
    step_grams: u32,
) -> Option<ProgressionSuggestion> {
    if rep_min == 0 || rep_min > rep_max || step_grams == 0 {
        return None;
    }
    let top = last.top_weight_grams?;
    // Reps of every working set done with the top weight
    let reps: Vec<u32> = working(&last.sets)
        .filter(|s| s.weight_grams == Some(top))
        .filter_map(|s| s.reps)
        .collect();
    let min = *reps.iter().min()?;
    let max = *reps.iter().max()?;

    let (kind, weight_grams, target_reps) = if min >= rep_max {
        (
            SuggestionKind::AddWeight,
            top.saturating_add(step_grams),
            rep_min,
        )
    } else if min < rep_min {
        (SuggestionKind::Repeat, top, rep_min)
    } else {
        (SuggestionKind::AddReps, top, min + 1)
    };

    Some(ProgressionSuggestion {
        kind,
        weight_grams,
        target_reps,
        last_weight_grams: top,
        last_sets: reps.len() as u32,
        last_min_reps: min,
        last_max_reps: max,
        rep_min,
        rep_max,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn lift(workout: i64, at: i64, kg: u32, reps: u32) -> PerformedSet {
        PerformedSet {
            workout_id: workout,
            performed_at: at,
            warm_up: false,
            weight_grams: Some(kg * 1000),
            reps: Some(reps),
            duration_seconds: None,
        }
    }

    fn bodyweight(workout: i64, at: i64, reps: u32) -> PerformedSet {
        PerformedSet {
            weight_grams: None,
            ..lift(workout, at, 0, reps)
        }
    }

    fn warm(set: PerformedSet) -> PerformedSet {
        PerformedSet {
            warm_up: true,
            ..set
        }
    }

    #[test]
    fn epley_by_hand() {
        // 100 kg x 10 -> 100 x (1 + 10/30) = 133.333 kg
        assert_eq!(estimated_1rm_grams(100_000, 10), Some(133_333));
        // One rep is the max itself
        assert_eq!(estimated_1rm_grams(100_000, 1), Some(100_000));
        // 60 kg x 5 -> 70 kg
        assert_eq!(estimated_1rm_grams(60_000, 5), Some(70_000));
        // No fair estimate
        assert_eq!(estimated_1rm_grams(100_000, 13), None);
        assert_eq!(estimated_1rm_grams(0, 5), None);
        assert_eq!(estimated_1rm_grams(100_000, 0), None);
    }

    #[test]
    fn no_history_means_no_records() {
        let r = records(&[]);
        assert_eq!(r.heaviest, None);
        assert_eq!(r.best_estimated_1rm, None);
        assert_eq!(r.most_reps, None);
        assert_eq!(r.longest, None);
        assert!(r.reps_at_weight.is_empty());
        assert!(sessions(&[]).is_empty());
    }

    #[test]
    fn one_set_is_every_record() {
        let r = records(&[lift(1, 10, 80, 5)]);
        assert_eq!(r.heaviest.as_ref().map(|h| h.value), Some(80_000));
        // 80 x (1 + 5/30) = 93.333 kg
        assert_eq!(r.best_estimated_1rm.as_ref().map(|h| h.value), Some(93_333));
        assert_eq!(r.reps_at_weight.len(), 1);
        // A weighted set is not a "reps without weight" record
        assert_eq!(r.most_reps, None);
    }

    #[test]
    fn a_tie_keeps_the_first_time() {
        let r = records(&[lift(1, 10, 100, 5), lift(2, 20, 100, 5)]);
        let heaviest = r.heaviest.expect("record");
        assert_eq!(heaviest.workout_id, 1);
        assert_eq!(heaviest.achieved_at, 10);
        assert_eq!(r.reps_at_weight[0].achieved_at, 10);
    }

    #[test]
    fn same_weight_more_reps_is_a_better_heaviest_set() {
        let r = records(&[lift(1, 10, 100, 3), lift(2, 20, 100, 6)]);
        let heaviest = r.heaviest.expect("record");
        assert_eq!(heaviest.reps, Some(6));
        assert_eq!(r.reps_at_weight[0].reps, 6);
    }

    #[test]
    fn warm_ups_never_count() {
        let sets = [warm(lift(1, 10, 140, 3)), lift(1, 10, 100, 5)];
        let r = records(&sets);
        assert_eq!(r.heaviest.map(|h| h.value), Some(100_000));
        let session = &sessions(&sets)[0];
        assert_eq!(session.working_sets, 1);
        assert_eq!(session.volume_grams, 500_000);
        // ...but the session still shows the warm-up set
        assert_eq!(session.sets.len(), 2);
    }

    #[test]
    fn a_deleted_set_takes_its_record_with_it() {
        // Records are worked out from the sets that exist. Deleting the 120 kg set is just
        // calling records() without it: the 100 kg set is the record again.
        let with = [lift(1, 10, 100, 5), lift(2, 20, 120, 2)];
        assert_eq!(records(&with).heaviest.map(|h| h.value), Some(120_000));
        let without = [lift(1, 10, 100, 5)];
        assert_eq!(records(&without).heaviest.map(|h| h.value), Some(100_000));
    }

    #[test]
    fn a_heavier_set_breaks_weight_and_1rm_records() {
        let before = records(&[lift(1, 10, 100, 5)]);
        let after = records(&[lift(1, 10, 100, 5), lift(2, 20, 105, 5)]);
        let broken = broken_records(&before, &after);
        assert_eq!(
            broken,
            vec![
                BrokenRecord {
                    kind: RecordKind::Weight,
                    value: 105_000,
                    previous: 100_000
                },
                BrokenRecord {
                    kind: RecordKind::OneRepMax,
                    value: 122_500,
                    previous: 116_667
                },
            ]
        );
    }

    #[test]
    fn a_tie_or_a_worse_set_is_not_a_new_record() {
        let before = records(&[lift(1, 10, 100, 5)]);
        let tie = records(&[lift(1, 10, 100, 5), lift(2, 20, 100, 5)]);
        assert!(broken_records(&before, &tie).is_empty());
        let worse = records(&[lift(1, 10, 100, 5), lift(2, 20, 80, 5)]);
        assert!(broken_records(&before, &worse).is_empty());
    }

    #[test]
    fn the_first_time_is_never_a_new_record() {
        let after = records(&[lift(1, 10, 100, 5)]);
        assert!(broken_records(&records(&[]), &after).is_empty());
    }

    #[test]
    fn more_reps_and_longer_time_are_records() {
        let timed = |at: i64, seconds: u32| PerformedSet {
            duration_seconds: Some(seconds),
            reps: None,
            ..bodyweight(at, at, 0)
        };
        let before = records(&[bodyweight(1, 10, 12), timed(2, 40)]);
        let after = records(&[
            bodyweight(1, 10, 12),
            timed(2, 40),
            bodyweight(3, 30, 13),
            timed(4, 50),
        ]);
        let kinds: Vec<RecordKind> = broken_records(&before, &after)
            .iter()
            .map(|b| b.kind)
            .collect();
        assert_eq!(kinds, vec![RecordKind::Reps, RecordKind::Time]);
    }

    #[test]
    fn reps_records_for_bodyweight_and_time() {
        let sets = [
            bodyweight(1, 10, 12),
            bodyweight(2, 20, 15),
            PerformedSet {
                duration_seconds: Some(45),
                reps: None,
                ..bodyweight(3, 30, 0)
            },
        ];
        let r = records(&sets);
        assert_eq!(r.most_reps.map(|m| m.value), Some(15));
        assert_eq!(r.longest.map(|l| l.value), Some(45));
        assert_eq!(r.heaviest, None);
    }

    #[test]
    fn reps_at_weight_lists_each_weight_once_heaviest_first() {
        let r = records(&[lift(1, 10, 60, 8), lift(1, 10, 80, 3), lift(2, 20, 60, 10)]);
        let pairs: Vec<(u32, u32)> = r
            .reps_at_weight
            .iter()
            .map(|x| (x.weight_grams, x.reps))
            .collect();
        assert_eq!(pairs, vec![(80_000, 3), (60_000, 10)]);
    }

    #[test]
    fn sessions_group_by_workout_newest_first() {
        let list = sessions(&[lift(1, 10, 60, 10), lift(1, 10, 70, 8), lift(2, 20, 75, 6)]);
        assert_eq!(list.len(), 2);
        assert_eq!(list[0].workout_id, 2);
        assert_eq!(list[1].working_sets, 2);
        // 60 x 10 + 70 x 8 = 1160 kg
        assert_eq!(list[1].volume_grams, 1_160_000);
        assert_eq!(list[1].top_weight_grams, Some(70_000));
        assert_eq!(list[1].total_reps, 18);
    }

    fn last_session(sets: &[PerformedSet]) -> SessionSummary {
        sessions(sets).remove(0)
    }

    #[test]
    fn every_set_at_the_top_adds_weight() {
        let last = last_session(&[
            lift(1, 10, 60, 12),
            lift(1, 10, 60, 12),
            lift(1, 10, 60, 13),
        ]);
        let s = suggest_progression(last, 8, 12, 2_500).expect("suggestion");
        assert_eq!(s.kind, SuggestionKind::AddWeight);
        assert_eq!((s.weight_grams, s.target_reps), (62_500, 8));
        assert_eq!(s.last_sets, 3);
    }

    #[test]
    fn inside_the_range_adds_a_rep() {
        let last = last_session(&[lift(1, 10, 60, 12), lift(1, 10, 60, 10), lift(1, 10, 60, 9)]);
        let s = suggest_progression(last, 8, 12, 2_500).expect("suggestion");
        assert_eq!(s.kind, SuggestionKind::AddReps);
        // The weakest set leads: 9 -> 10
        assert_eq!((s.weight_grams, s.target_reps), (60_000, 10));
    }

    #[test]
    fn under_the_range_repeats_the_weight() {
        let last = last_session(&[lift(1, 10, 60, 8), lift(1, 10, 60, 6)]);
        let s = suggest_progression(last, 8, 12, 2_500).expect("suggestion");
        assert_eq!(s.kind, SuggestionKind::Repeat);
        assert_eq!((s.weight_grams, s.target_reps), (60_000, 8));
    }

    #[test]
    fn only_the_top_weight_and_no_warm_ups_count() {
        // The light back-off set and the warm-up do not hold back the suggestion
        let last = last_session(&[
            warm(lift(1, 10, 40, 5)),
            lift(1, 10, 60, 12),
            lift(1, 10, 50, 6),
        ]);
        let s = suggest_progression(last, 8, 12, 2_500).expect("suggestion");
        assert_eq!(s.kind, SuggestionKind::AddWeight);
        assert_eq!(s.last_sets, 1);
    }

    #[test]
    fn no_suggestion_without_weight_or_with_a_bad_range() {
        let bodyweight_only = last_session(&[bodyweight(1, 10, 15)]);
        assert_eq!(suggest_progression(bodyweight_only, 8, 12, 2_500), None);
        let last = last_session(&[lift(1, 10, 60, 10)]);
        assert_eq!(suggest_progression(last.clone(), 12, 8, 2_500), None);
        assert_eq!(suggest_progression(last, 8, 12, 0), None);
    }

    // Sessions as the screen gets them: from the sets, newest first
    fn timeline(sets: Vec<PerformedSet>, log_type: LogType) -> Vec<RecordPoint> {
        record_timeline(sessions(&sets), log_type)
    }

    #[test]
    fn timeline_without_history_is_empty() {
        assert!(timeline(vec![], LogType::WeightReps).is_empty());
    }

    #[test]
    fn timeline_first_workout_is_not_a_record() {
        let points = timeline(vec![lift(1, 100, 60, 5)], LogType::WeightReps);
        assert_eq!(points.len(), 1);
        assert_eq!(points[0].best_so_far, 70_000); // 60 x 5 -> 70 kg estimated
        assert!(!points[0].is_new_record);
    }

    #[test]
    fn timeline_marks_records_keeps_the_best_and_ignores_ties() {
        let sets = vec![
            lift(1, 100, 60, 5), // 70 kg
            lift(2, 200, 65, 5), // 75.8 kg: record
            lift(3, 300, 60, 5), // 70 kg: weaker, the best stays
            lift(4, 400, 65, 5), // equals the record: not a new one
            lift(5, 500, 70, 5), // 81.7 kg: record
        ];
        let points = timeline(sets, LogType::WeightReps);
        let records: Vec<bool> = points.iter().map(|p| p.is_new_record).collect();
        assert_eq!(records, vec![false, true, false, false, true]);
        let best: Vec<u32> = points.iter().map(|p| p.best_so_far).collect();
        assert_eq!(best, vec![70_000, 75_833, 75_833, 75_833, 81_667]);
        // Oldest first, ready to draw left to right
        let times: Vec<i64> = points.iter().map(|p| p.performed_at).collect();
        assert_eq!(times, vec![100, 200, 300, 400, 500]);
    }

    #[test]
    fn timeline_ignores_warm_ups_and_skips_workouts_without_a_number() {
        let sets = vec![
            lift(1, 100, 60, 5),
            // Workout 2 has only a heavy warm-up: nothing to show
            warm(lift(2, 200, 100, 5)),
            // Workout 3: a heavy warm-up and a normal set. Only the normal set counts.
            warm(lift(3, 300, 100, 5)),
            lift(3, 300, 62, 5),
        ];
        let points = timeline(sets, LogType::WeightReps);
        assert_eq!(points.len(), 2);
        assert_eq!(points[1].performed_at, 300);
        assert_eq!(points[1].best_so_far, 72_333); // 62 kg x 5, not the 100 kg warm-up
        assert!(points[1].is_new_record);
    }

    #[test]
    fn timeline_uses_the_heaviest_weight_when_there_is_no_fair_estimate() {
        // 20 reps give no 1RM estimate, so the weight itself is followed
        let points = timeline(
            vec![lift(1, 100, 40, 20), lift(2, 200, 45, 20)],
            LogType::WeightReps,
        );
        assert_eq!(points[0].best_so_far, 40_000);
        assert_eq!(points[1].best_so_far, 45_000);
        assert!(points[1].is_new_record);
    }

    #[test]
    fn timeline_for_reps_and_time() {
        let reps = timeline(
            vec![
                bodyweight(1, 100, 10),
                bodyweight(2, 200, 8),
                bodyweight(3, 300, 12),
            ],
            LogType::RepsOnly,
        );
        let best: Vec<u32> = reps.iter().map(|p| p.best_so_far).collect();
        assert_eq!(best, vec![10, 10, 12]);
        assert_eq!(
            reps.iter().map(|p| p.is_new_record).collect::<Vec<_>>(),
            vec![false, false, true]
        );

        let plank = |workout: i64, at: i64, seconds: u32| PerformedSet {
            weight_grams: None,
            reps: None,
            duration_seconds: Some(seconds),
            ..lift(workout, at, 0, 0)
        };
        let time = timeline(vec![plank(1, 100, 30), plank(2, 200, 45)], LogType::Time);
        assert_eq!(time[1].best_so_far, 45);
        assert!(time[1].is_new_record);
    }
}
