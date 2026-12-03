// Muscle balance: do you train what you push as much as what you pull, and the upper body as
// much as the lower body? Pure rules over the sets per muscle (see `MuscleSets` in stats.rs).
//
// These are rules of thumb, not medical advice: they only point at a big difference.

use crate::model::Muscle;
use crate::stats::MuscleSets;

// Fewer sets than this on an axis is too little to say anything
pub const MIN_SETS: u32 = 8;
// How many times bigger one side can be before it is called out
pub const PUSH_PULL_LIMIT: f64 = 1.5;
// Upper body has more muscles than lower body, so it gets more room
pub const UPPER_LOWER_LIMIT: f64 = 2.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum BalanceVerdict {
    Balanced,
    // The first side of the axis (push / upper) is much bigger
    FirstHigher,
    // The second side (pull / lower) is much bigger
    SecondHigher,
    NotEnoughData,
}

// One axis of the balance: the sets on each side and what they say
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct BalanceLine {
    pub first_sets: u32,
    pub second_sets: u32,
    pub verdict: BalanceVerdict,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct MuscleBalance {
    // Push (chest, shoulders, triceps) against pull (back, biceps)
    pub push_pull: BalanceLine,
    // Upper body against lower body
    pub upper_lower: BalanceLine,
}

fn is_push(muscle: &Muscle) -> bool {
    matches!(muscle, Muscle::Chest | Muscle::Shoulders | Muscle::Triceps)
}

fn is_pull(muscle: &Muscle) -> bool {
    matches!(
        muscle,
        Muscle::Lats | Muscle::MiddleBack | Muscle::Traps | Muscle::Biceps
    )
}

fn is_lower(muscle: &Muscle) -> bool {
    matches!(
        muscle,
        Muscle::Quadriceps
            | Muscle::Hamstrings
            | Muscle::Glutes
            | Muscle::Calves
            | Muscle::Adductors
            | Muscle::Abductors
    )
}

fn is_upper(muscle: &Muscle) -> bool {
    is_push(muscle) || is_pull(muscle) || matches!(muscle, Muscle::Forearms | Muscle::Neck)
}

fn judge(first: u32, second: u32, limit: f64) -> BalanceVerdict {
    if first + second < MIN_SETS {
        return BalanceVerdict::NotEnoughData;
    }
    // Compared by multiplying, so a side with zero sets needs no division
    let (first_f, second_f) = (f64::from(first), f64::from(second));
    if first_f > second_f * limit {
        BalanceVerdict::FirstHigher
    } else if second_f > first_f * limit {
        BalanceVerdict::SecondHigher
    } else {
        BalanceVerdict::Balanced
    }
}

fn sets_where(muscles: &[MuscleSets], test: fn(&Muscle) -> bool) -> u32 {
    muscles
        .iter()
        .filter(|m| test(&m.muscle))
        .map(|m| m.sets)
        .sum()
}

// Core muscles (abs, lower back) count for neither side
#[uniffi::export]
pub fn muscle_balance(muscles: Vec<MuscleSets>) -> MuscleBalance {
    let push = sets_where(&muscles, is_push);
    let pull = sets_where(&muscles, is_pull);
    let upper = sets_where(&muscles, is_upper);
    let lower = sets_where(&muscles, is_lower);
    MuscleBalance {
        push_pull: BalanceLine {
            first_sets: push,
            second_sets: pull,
            verdict: judge(push, pull, PUSH_PULL_LIMIT),
        },
        upper_lower: BalanceLine {
            first_sets: upper,
            second_sets: lower,
            verdict: judge(upper, lower, UPPER_LOWER_LIMIT),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sets(list: &[(Muscle, u32)]) -> Vec<MuscleSets> {
        list.iter()
            .cloned()
            .map(|(muscle, sets)| MuscleSets { muscle, sets })
            .collect()
    }

    #[test]
    fn nothing_trained_is_not_enough_data() {
        let b = muscle_balance(Vec::new());
        assert_eq!(b.push_pull.verdict, BalanceVerdict::NotEnoughData);
        assert_eq!(b.upper_lower.verdict, BalanceVerdict::NotEnoughData);
    }

    #[test]
    fn too_few_sets_is_not_enough_data() {
        // 3 push + 2 pull = 5, under the minimum of 8
        let b = muscle_balance(sets(&[(Muscle::Chest, 3), (Muscle::Lats, 2)]));
        assert_eq!(b.push_pull.verdict, BalanceVerdict::NotEnoughData);
    }

    #[test]
    fn push_and_pull_close_together_are_balanced() {
        // 12 push (chest 6, shoulders 3, triceps 3) against 10 pull: 12 <= 10 x 1.5
        let b = muscle_balance(sets(&[
            (Muscle::Chest, 6),
            (Muscle::Shoulders, 3),
            (Muscle::Triceps, 3),
            (Muscle::Lats, 6),
            (Muscle::Biceps, 4),
        ]));
        assert_eq!((b.push_pull.first_sets, b.push_pull.second_sets), (12, 10));
        assert_eq!(b.push_pull.verdict, BalanceVerdict::Balanced);
    }

    #[test]
    fn a_lot_more_push_than_pull_is_called_out() {
        // 16 against 6: 16 > 6 x 1.5
        let b = muscle_balance(sets(&[(Muscle::Chest, 16), (Muscle::MiddleBack, 6)]));
        assert_eq!(b.push_pull.verdict, BalanceVerdict::FirstHigher);
    }

    #[test]
    fn a_side_with_zero_sets_is_called_out_without_dividing() {
        let b = muscle_balance(sets(&[(Muscle::Lats, 10)]));
        assert_eq!(b.push_pull.verdict, BalanceVerdict::SecondHigher);
    }

    #[test]
    fn exactly_at_the_limit_is_still_balanced() {
        // 12 against 8: 12 == 8 x 1.5, not above it
        let b = muscle_balance(sets(&[(Muscle::Chest, 12), (Muscle::Lats, 8)]));
        assert_eq!(b.push_pull.verdict, BalanceVerdict::Balanced);
    }

    #[test]
    fn upper_against_lower_uses_a_wider_limit_and_ignores_the_core() {
        // Upper 18 (chest 10 + lats 8), lower 10: 18 <= 10 x 2. The abs add to neither side.
        let balanced = muscle_balance(sets(&[
            (Muscle::Chest, 10),
            (Muscle::Lats, 8),
            (Muscle::Quadriceps, 6),
            (Muscle::Glutes, 4),
            (Muscle::Abdominals, 30),
        ]));
        assert_eq!(
            (
                balanced.upper_lower.first_sets,
                balanced.upper_lower.second_sets
            ),
            (18, 10)
        );
        assert_eq!(balanced.upper_lower.verdict, BalanceVerdict::Balanced);

        // Lower 4 against upper 18: 18 > 4 x 2
        let legs_skipped = muscle_balance(sets(&[
            (Muscle::Chest, 10),
            (Muscle::Lats, 8),
            (Muscle::Quadriceps, 4),
        ]));
        assert_eq!(
            legs_skipped.upper_lower.verdict,
            BalanceVerdict::FirstHigher
        );
    }
}
