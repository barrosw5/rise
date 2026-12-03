// Estimated strength level, fully offline: your estimated one-rep max (1RM) divided by your body
// weight, compared with a table of percentiles.
//
// Source of the numbers: van den Hoek DJ, Beaumont PL, van den Hoek AK, et al. "Normative data
// for the squat, bench press and deadlift exercises in powerlifting: Data from 809,986
// competition entries". J Sci Med Sport 2024; 27(10):734-742. doi:10.1016/j.jsams.2024.07.005
// Licence: CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). The values below are the
// cut-points of Tables 3 and 4 (relative strength = weight lifted / body weight), copied as
// printed. The authors' data comes from OpenPowerlifting (drug-tested, unequipped meets).
//
// IMPORTANT: these are percentiles among COMPETITION POWERLIFTERS, not among the general
// population. A "Novice" here is already stronger than most people who never trained. The screen
// must always say so. Pure rules: no database, no clock (the caller passes the age).

use crate::model::Sex;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum StrengthLift {
    Squat,
    BenchPress,
    Deadlift,
}

// The ladder. Each step starts at a percentile of the table (see STEP_START_INDEX)
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, uniffi::Enum)]
pub enum StrengthStep {
    Beginner,
    Novice,
    Intermediate,
    Advanced,
    Expert,
    Elite,
}

const STEPS: [StrengthStep; 6] = [
    StrengthStep::Beginner,
    StrengthStep::Novice,
    StrengthStep::Intermediate,
    StrengthStep::Advanced,
    StrengthStep::Expert,
    StrengthStep::Elite,
];

// Position in a row of 9 cut-points (10th, 20th ... 90th) where steps 1..=5 start:
// Novice 10th, Intermediate 30th, Advanced 50th, Expert 70th, Elite 90th.
// Beginner has no start: it is everything below the 10th percentile.
const STEP_START_INDEX: [usize; 5] = [0, 2, 4, 6, 8];

// Youngest age with data in the paper
pub const MIN_AGE: u32 = 12;

// The result for one lift
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct StrengthLevel {
    pub lift: StrengthLift,
    pub step: StrengthStep,
    // Estimated 1RM divided by body weight
    pub ratio: f64,
    // Estimated percentile among powerlifters of your sex and age group (0 to 99)
    pub percentile: f64,
    // None at the top step
    pub next_step: Option<StrengthStep>,
    // How far you are from this step to the next one: 0.0 to 1.0 (1.0 at the top)
    pub progress_to_next: f64,
    // The 1RM that reaches the next step, in grams, for your current body weight
    pub next_target_grams: Option<u32>,
}

// One row = the 10th ... 90th percentile cut-points, smallest first
type Row = [f64; 9];

// Age groups of the paper: 12-17, 18-35, 36-59, 60-79, 80+
type ByAge = [Row; 5];

// Where `a` lies in the age groups (None below 12)
fn age_group(age_years: u32) -> Option<usize> {
    match age_years {
        0..=11 => None,
        12..=17 => Some(0),
        18..=35 => Some(1),
        36..=59 => Some(2),
        60..=79 => Some(3),
        _ => Some(4),
    }
}

// Table 3 (females)
const FEMALE_SQUAT: ByAge = [
    [1.01, 1.15, 1.26, 1.36, 1.45, 1.55, 1.65, 1.77, 1.95],
    [1.23, 1.40, 1.52, 1.62, 1.72, 1.82, 1.93, 2.07, 2.26],
    [1.01, 1.17, 1.30, 1.41, 1.51, 1.61, 1.73, 1.85, 2.05],
    [0.72, 0.87, 0.99, 1.08, 1.17, 1.26, 1.36, 1.48, 1.65],
    [0.29, 0.32, 0.49, 0.55, 0.67, 0.78, 0.90, 0.96, 1.01],
];
const FEMALE_BENCH: ByAge = [
    [0.56, 0.63, 0.70, 0.75, 0.81, 0.87, 0.94, 1.02, 1.14],
    [0.67, 0.77, 0.84, 0.90, 0.96, 1.03, 1.10, 1.20, 1.35],
    [0.62, 0.70, 0.77, 0.84, 0.90, 0.97, 1.04, 1.14, 1.28],
    [0.49, 0.56, 0.62, 0.67, 0.72, 0.77, 0.85, 0.93, 1.04],
    [0.41, 0.43, 0.46, 0.49, 0.55, 0.59, 0.67, 0.74, 0.92],
];
const FEMALE_DEADLIFT: ByAge = [
    [1.26, 1.43, 1.55, 1.66, 1.76, 1.87, 1.98, 2.11, 2.30],
    [1.49, 1.68, 1.82, 1.94, 2.06, 2.17, 2.30, 2.45, 2.66],
    [1.32, 1.50, 1.64, 1.76, 1.88, 2.00, 2.13, 2.28, 2.51],
    [1.11, 1.27, 1.39, 1.49, 1.60, 1.71, 1.85, 1.98, 2.19],
    [0.61, 0.70, 0.84, 0.97, 1.16, 1.28, 1.47, 1.61, 1.68],
];

// Table 4 (males)
const MALE_SQUAT: ByAge = [
    [1.32, 1.52, 1.67, 1.80, 1.92, 2.04, 2.16, 2.30, 2.50],
    [1.75, 1.93, 2.06, 2.17, 2.28, 2.38, 2.50, 2.63, 2.83],
    [1.48, 1.67, 1.81, 1.92, 2.03, 2.13, 2.24, 2.38, 2.58],
    [1.04, 1.23, 1.38, 1.50, 1.62, 1.74, 1.85, 1.98, 2.16],
    [0.52, 0.79, 0.89, 0.99, 1.11, 1.22, 1.37, 1.52, 1.72],
];
// The printed 20th percentile of 36-59 (1.26) has a confidence interval that does not contain it
// (1.29 to 1.27): probably a typo in the paper. It fits between its neighbours, so it is kept.
const MALE_BENCH: ByAge = [
    [0.85, 0.99, 1.09, 1.17, 1.24, 1.32, 1.40, 1.49, 1.63],
    [1.19, 1.31, 1.40, 1.48, 1.56, 1.63, 1.71, 1.81, 1.96],
    [1.13, 1.26, 1.36, 1.44, 1.51, 1.59, 1.67, 1.77, 1.92],
    [0.88, 1.00, 1.09, 1.16, 1.23, 1.30, 1.38, 1.47, 1.60],
    [0.61, 0.73, 0.80, 0.86, 0.93, 1.00, 1.10, 1.21, 1.31],
];
// 18-35, 30th percentile: printed 2.40 with an interval of 2.38 to 2.39, so it may be 2.39. The
// difference is irrelevant for a ladder, and it is kept as printed.
const MALE_DEADLIFT: ByAge = [
    [1.61, 1.85, 2.01, 2.15, 2.28, 2.41, 2.53, 2.69, 2.90],
    [2.03, 2.24, 2.40, 2.51, 2.63, 2.75, 2.87, 3.03, 3.25],
    [1.75, 1.95, 2.09, 2.22, 2.34, 2.46, 2.59, 2.75, 2.98],
    [1.42, 1.61, 1.75, 1.89, 2.02, 2.14, 2.27, 2.44, 2.64],
    [0.96, 1.12, 1.24, 1.40, 1.50, 1.63, 1.81, 2.07, 2.30],
];

fn row(sex: Sex, lift: StrengthLift, group: usize) -> &'static Row {
    let table: &'static ByAge = match (sex, lift) {
        (Sex::Female, StrengthLift::Squat) => &FEMALE_SQUAT,
        (Sex::Female, StrengthLift::BenchPress) => &FEMALE_BENCH,
        (Sex::Female, StrengthLift::Deadlift) => &FEMALE_DEADLIFT,
        (Sex::Male, StrengthLift::Squat) => &MALE_SQUAT,
        (Sex::Male, StrengthLift::BenchPress) => &MALE_BENCH,
        (Sex::Male, StrengthLift::Deadlift) => &MALE_DEADLIFT,
    };
    &table[group]
}

// Percentile of `ratio` in a row, by straight lines between the cut-points.
// Under the 10th it runs from 0 (ratio 0); over the 90th it continues with the slope of the last
// gap. The result is kept between 0 and 99, because "100th" does not exist.
fn percentile_of(ratio: f64, cuts: &Row) -> f64 {
    let percentile = if ratio < cuts[0] {
        10.0 * ratio / cuts[0]
    } else if ratio >= cuts[8] {
        90.0 + 10.0 * (ratio - cuts[8]) / (cuts[8] - cuts[7])
    } else {
        // The last i where cuts[i] <= ratio (there is one: ratio >= cuts[0])
        let i = (0..8).rev().find(|&i| cuts[i] <= ratio).unwrap_or(0);
        let span = cuts[i + 1] - cuts[i];
        let inside = if span > 0.0 {
            (ratio - cuts[i]) / span
        } else {
            0.0
        };
        10.0 * (i as f64 + 1.0) + 10.0 * inside
    };
    percentile.clamp(0.0, 99.0)
}

// The step you are on (its index in STEPS): how many step starts you have reached
fn step_index(ratio: f64, cuts: &Row) -> usize {
    STEP_START_INDEX
        .iter()
        .filter(|&&start| ratio >= cuts[start])
        .count()
}

// Level of one lift. `one_rm_grams` is the best estimated 1RM (see `estimated_1rm_grams` in
// progress.rs). None when there is nothing to compare: age under 12, or no body weight or 1RM.
#[uniffi::export]
pub fn strength_level(
    lift: StrengthLift,
    sex: Sex,
    age_years: u32,
    body_weight_grams: u32,
    one_rm_grams: u32,
) -> Option<StrengthLevel> {
    if body_weight_grams == 0 || one_rm_grams == 0 {
        return None;
    }
    let cuts = row(sex, lift, age_group(age_years)?);
    let ratio = f64::from(one_rm_grams) / f64::from(body_weight_grams);

    let index = step_index(ratio, cuts);
    let (next_step, progress_to_next, next_target_grams) = if index == STEPS.len() - 1 {
        (None, 1.0, None)
    } else {
        // Where this step starts (Beginner starts at ratio 0) and where the next one starts
        let floor = if index == 0 {
            0.0
        } else {
            cuts[STEP_START_INDEX[index - 1]]
        };
        let ceiling = cuts[STEP_START_INDEX[index]];
        let progress = ((ratio - floor) / (ceiling - floor)).clamp(0.0, 1.0);
        // Rounded to the nearest gram (rounding up could overshoot by one gram on float noise)
        let target = (ceiling * f64::from(body_weight_grams)).round() as u32;
        (Some(STEPS[index + 1]), progress, Some(target))
    };

    Some(StrengthLevel {
        lift,
        step: STEPS[index],
        ratio,
        percentile: percentile_of(ratio, cuts),
        next_step,
        progress_to_next,
        next_target_grams,
    })
}

pub const ALL_LIFTS: [StrengthLift; 3] = [
    StrengthLift::Squat,
    StrengthLift::BenchPress,
    StrengthLift::Deadlift,
];

// The exercises of the catalog that count for a lift. The best of them is the one that is used.
fn exercise_ids(lift: StrengthLift) -> &'static [&'static str] {
    match lift {
        StrengthLift::Squat => &["Barbell_Squat", "Barbell_Full_Squat"],
        StrengthLift::BenchPress => &["Barbell_Bench_Press_-_Medium_Grip"],
        StrengthLift::Deadlift => &["Barbell_Deadlift"],
    }
}

#[uniffi::export]
pub fn strength_exercise_ids(lift: StrengthLift) -> Vec<String> {
    exercise_ids(lift).iter().map(|id| id.to_string()).collect()
}

// The lift an exercise of the catalog stands for, if it is one of the three
#[uniffi::export]
pub fn strength_lift_for_exercise(exercise_id: String) -> Option<StrengthLift> {
    ALL_LIFTS
        .into_iter()
        .find(|lift| exercise_ids(*lift).contains(&exercise_id.as_str()))
}

#[cfg(test)]
mod tests {
    use super::*;

    const BW: u32 = 80_000; // 80 kg

    fn level(lift: StrengthLift, sex: Sex, age: u32, one_rm_kg: u32) -> StrengthLevel {
        strength_level(lift, sex, age, BW, one_rm_kg * 1000).expect("there is data")
    }

    #[test]
    fn every_row_only_goes_up() {
        // Catches a typo when copying the tables: the percentiles must never go down
        let all = [
            &FEMALE_SQUAT,
            &FEMALE_BENCH,
            &FEMALE_DEADLIFT,
            &MALE_SQUAT,
            &MALE_BENCH,
            &MALE_DEADLIFT,
        ];
        for table in all {
            for cuts in table {
                assert!(cuts.windows(2).all(|w| w[0] < w[1]), "{cuts:?}");
            }
        }
    }

    #[test]
    fn age_groups_follow_the_paper() {
        assert_eq!(age_group(11), None);
        assert_eq!(age_group(12), Some(0));
        assert_eq!(age_group(17), Some(0));
        assert_eq!(age_group(18), Some(1));
        assert_eq!(age_group(35), Some(1));
        assert_eq!(age_group(36), Some(2));
        assert_eq!(age_group(59), Some(2));
        assert_eq!(age_group(60), Some(3));
        assert_eq!(age_group(79), Some(3));
        assert_eq!(age_group(80), Some(4));
        assert_eq!(age_group(95), Some(4));
    }

    #[test]
    fn nothing_to_compare_gives_none() {
        let sq = StrengthLift::Squat;
        assert!(strength_level(sq, Sex::Male, 11, BW, 100_000).is_none());
        assert!(strength_level(sq, Sex::Male, 25, 0, 100_000).is_none());
        assert!(strength_level(sq, Sex::Male, 25, BW, 0).is_none());
    }

    #[test]
    fn a_cut_point_is_that_percentile_and_starts_its_step() {
        // Male, 18-35, squat: 10th = 1.75, 50th = 2.28, 90th = 2.83 (x 80 kg)
        let novice = level(StrengthLift::Squat, Sex::Male, 25, 140); // 1.75
        assert_eq!(novice.step, StrengthStep::Novice);
        assert!((novice.percentile - 10.0).abs() < 1e-9);

        let advanced = level(StrengthLift::Squat, Sex::Male, 25, 183); // 2.2875
        assert_eq!(advanced.step, StrengthStep::Advanced);

        let elite = level(StrengthLift::Squat, Sex::Male, 25, 227); // 2.8375
        assert_eq!(elite.step, StrengthStep::Elite);
        assert_eq!(elite.next_step, None);
        assert_eq!(elite.next_target_grams, None);
        assert!((elite.progress_to_next - 1.0).abs() < 1e-9);
    }

    #[test]
    fn just_under_a_start_is_still_the_step_before() {
        // 2.27 x 80 kg = 181.6 kg is under the 50th (2.28): Intermediate
        let l = strength_level(StrengthLift::Squat, Sex::Male, 25, BW, 181_600).unwrap();
        assert_eq!(l.step, StrengthStep::Intermediate);
        assert_eq!(l.next_step, Some(StrengthStep::Advanced));
        // Target = 2.28 x 80 kg = 182.4 kg
        assert_eq!(l.next_target_grams, Some(182_400));
    }

    #[test]
    fn a_beginner_sees_progress_towards_novice() {
        // Female, 18-35, bench: 10th = 0.67 -> 53.6 kg. Half of that is 26.8 kg: 50% of the way
        let l = strength_level(StrengthLift::BenchPress, Sex::Female, 30, BW, 26_800).unwrap();
        assert_eq!(l.step, StrengthStep::Beginner);
        assert_eq!(l.next_step, Some(StrengthStep::Novice));
        assert!((l.progress_to_next - 0.5).abs() < 1e-9);
        assert_eq!(l.next_target_grams, Some(53_600));
        // Under the 10th, the percentile runs from 0: half the ratio is the 5th percentile
        assert!((l.percentile - 5.0).abs() < 1e-9);
    }

    #[test]
    fn progress_inside_a_step_is_between_its_start_and_the_next_start() {
        // Male 18-35 squat: Novice starts at 1.75, Intermediate at 2.06. Halfway: 1.905
        let l = strength_level(StrengthLift::Squat, Sex::Male, 25, BW, 152_400).unwrap();
        assert_eq!(l.step, StrengthStep::Novice);
        assert!((l.progress_to_next - 0.5).abs() < 1e-9);
    }

    #[test]
    fn percentile_is_a_straight_line_between_cut_points() {
        // 10th = 1.75 and 20th = 1.93: ratio 1.84 is halfway, so the 15th
        let cuts = &MALE_SQUAT[1];
        assert!((percentile_of(1.84, cuts) - 15.0).abs() < 1e-9);
    }

    #[test]
    fn percentile_never_reaches_100() {
        let cuts = &MALE_SQUAT[1];
        assert_eq!(percentile_of(10.0, cuts), 99.0);
        assert_eq!(percentile_of(0.0, cuts), 0.0);
    }

    #[test]
    fn the_same_lift_is_judged_by_age_and_sex() {
        // Same 1RM / body weight (1.5 x): a Male 25 is a Beginner in the squat (10th is 1.75),
        // a Female 25 is Novice (10th is 1.23, 30th is 1.52), and a Male 70 is Intermediate (30th is 1.38)
        assert_eq!(
            level(StrengthLift::Squat, Sex::Male, 25, 120).step,
            StrengthStep::Beginner
        );
        assert_eq!(
            level(StrengthLift::Squat, Sex::Female, 25, 120).step,
            StrengthStep::Novice
        );
        assert_eq!(
            level(StrengthLift::Squat, Sex::Male, 70, 120).step,
            StrengthStep::Intermediate
        );
    }

    #[test]
    fn catalog_exercises_map_to_the_three_lifts() {
        let id = |s: &str| strength_lift_for_exercise(s.to_string());
        assert_eq!(id("Barbell_Squat"), Some(StrengthLift::Squat));
        assert_eq!(id("Barbell_Full_Squat"), Some(StrengthLift::Squat));
        assert_eq!(
            id("Barbell_Bench_Press_-_Medium_Grip"),
            Some(StrengthLift::BenchPress)
        );
        assert_eq!(id("Barbell_Deadlift"), Some(StrengthLift::Deadlift));
        assert_eq!(id("Romanian_Deadlift"), None);
    }
}
