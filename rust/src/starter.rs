use rusqlite::{Connection, params};
use std::time::{SystemTime, UNIX_EPOCH};

// One exercise of a starter routine: catalogue id, sets, target (reps, or seconds for
// timed exercises) and rest in seconds
struct Item {
    exercise_id: &'static str,
    sets: u32,
    target: u32,
    rest_seconds: u32,
}

struct Starter {
    name: &'static str,
    notes: &'static str,
    items: &'static [Item],
}

// Shorthand: `reps(id)` is 3 sets of 10, `hold(id)` is 3 sets of 30 seconds
const fn reps(exercise_id: &'static str, rest_seconds: u32) -> Item {
    Item {
        exercise_id,
        sets: 3,
        target: 10,
        rest_seconds,
    }
}

const fn hold(exercise_id: &'static str, rest_seconds: u32) -> Item {
    Item {
        exercise_id,
        sets: 3,
        target: 30,
        rest_seconds,
    }
}

// Routines to start from. They are normal routines: the user can edit or delete them.
const STARTERS: &[Starter] = &[
    Starter {
        name: "Push",
        notes: "Chest, shoulders and triceps. 3 sets of 10.",
        items: &[
            reps("Barbell_Bench_Press_-_Medium_Grip", 90),
            reps("Incline_Dumbbell_Press", 90),
            reps("Dumbbell_Shoulder_Press", 90),
            reps("Side_Lateral_Raise", 60),
            reps("Triceps_Pushdown", 60),
            reps("Dips_-_Triceps_Version", 60),
        ],
    },
    Starter {
        name: "Pull",
        notes: "Back and biceps. 3 sets of 10.",
        items: &[
            reps("Bent_Over_Barbell_Row", 90),
            reps("Wide-Grip_Lat_Pulldown", 90),
            reps("Dumbbell_Incline_Row", 90),
            reps("Face_Pull", 60),
            reps("Barbell_Curl", 60),
            reps("Alternate_Hammer_Curl", 60),
        ],
    },
    Starter {
        name: "Legs",
        notes: "Quads, hamstrings, glutes and calves. 3 sets of 10.",
        items: &[
            reps("Barbell_Squat", 120),
            reps("Romanian_Deadlift", 120),
            reps("Leg_Press", 90),
            reps("Dumbbell_Lunges", 90),
            reps("Lying_Leg_Curls", 60),
            reps("Standing_Calf_Raises", 60),
        ],
    },
    Starter {
        name: "Flexibility",
        notes: "Full-body stretching. 3 holds of 30 seconds each.",
        items: &[
            hold("Hamstring_Stretch", 15),
            hold("Kneeling_Hip_Flexor", 15),
            hold("Standing_Elevated_Quad_Stretch", 15),
            hold("Standing_Gastrocnemius_Calf_Stretch", 15),
            hold("Chest_And_Front_Of_Shoulder_Stretch", 15),
            hold("Cat_Stretch", 15),
            hold("Childs_Pose", 15),
        ],
    },
    Starter {
        name: "Abs",
        notes: "Core. 3 sets of 10, and 30-second holds for the plank and side bridge.",
        items: &[
            reps("Crunches", 45),
            reps("Cable_Crunch", 60),
            reps("Flat_Bench_Lying_Leg_Raise", 45),
            reps("Russian_Twist", 45),
            hold("Plank", 45),
            hold("Side_Bridge", 45),
        ],
    },
    Starter {
        name: "Knee recovery",
        notes: "Gentle, low-impact work around the knee. Keep it pain-free and light. \
                This is a general idea, not medical advice: ask a physiotherapist first.",
        items: &[
            // A 5-minute warm-up on the stationary bike, as one timed set
            Item {
                exercise_id: "Bicycling_Stationary",
                sets: 1,
                target: 300,
                rest_seconds: 30,
            },
            reps("Butt_Lift_Bridge", 60),
            reps("Single_Leg_Glute_Bridge", 60),
            reps("Lying_Leg_Curls", 60),
            reps("Thigh_Abductor", 60),
            reps("Standing_Calf_Raises", 60),
            reps("Step-up_with_Knee_Raise", 60),
        ],
    },
];

// Creates the starter routines ONCE. The database version is the memory of it: from
// version 4 on they were already created, so a routine the user deletes never comes back.
pub fn seed_starter_templates(conn: &Connection) -> Result<(), rusqlite::Error> {
    let version: u32 = conn.query_row("PRAGMA user_version;", [], |row| row.get(0))?;
    if version >= 4 {
        return Ok(());
    }

    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);

    // All routines and the new version together, or nothing
    let tx = conn.unchecked_transaction()?;
    for starter in STARTERS {
        tx.execute(
            "INSERT INTO template (name, notes, created_at) VALUES (?1, ?2, ?3);",
            params![starter.name, starter.notes, now],
        )?;
        let template_id = tx.last_insert_rowid();
        for (position, item) in starter.items.iter().enumerate() {
            tx.execute(
                "INSERT INTO template_exercise
                     (template_id, exercise_id, position, target_sets, rest_seconds, target_value)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6);",
                params![
                    template_id,
                    item.exercise_id,
                    position as i64,
                    item.sets,
                    item.rest_seconds,
                    item.target
                ],
            )?;
        }
    }
    tx.execute_batch("PRAGMA user_version = 4;")?;
    tx.commit()?;
    Ok(())
}
