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
    // The same texts in Portuguese from Portugal (used by localize_starters)
    name_pt: &'static str,
    notes_pt: &'static str,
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
        name_pt: "Push (empurrar)",
        notes_pt: "Peito, ombros e tríceps. 3 séries de 10.",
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
        name_pt: "Pull (puxar)",
        notes_pt: "Costas e bíceps. 3 séries de 10.",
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
        name_pt: "Pernas",
        notes_pt: "Quadríceps, isquiotibiais, glúteos e gémeos. 3 séries de 10.",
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
        name_pt: "Flexibilidade",
        notes_pt: "Alongamentos de corpo inteiro. 3 manutenções de 30 segundos cada.",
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
        name_pt: "Abdominais",
        notes_pt: "Core. 3 séries de 10, e 30 segundos na prancha e na ponte lateral.",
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
        name_pt: "Recuperação do joelho",
        notes_pt: "Trabalho suave e de baixo impacto à volta do joelho. Sem dor e com carga leve. É uma ideia geral, não aconselhamento médico: fala primeiro com um fisioterapeuta.",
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
                    // 90 s is the usual rest: those follow the rest chosen in the settings
                    // (the same as migration 006 does for routines that already exist)
                    (item.rest_seconds != 90).then_some(item.rest_seconds),
                    item.target
                ],
            )?;
        }
    }
    tx.execute_batch("PRAGMA user_version = 4;")?;
    tx.commit()?;
    Ok(())
}

// Shows the starter routines in the chosen language ("pt" or "en"). A routine is changed only
// while its name AND description are still exactly the ones the app wrote, in either language,
// so anything the user renamed or edited is never touched.
pub fn localize_starters(conn: &Connection, language: &str) -> Result<(), rusqlite::Error> {
    let portuguese = language == "pt";
    for starter in STARTERS {
        let (target_name, target_notes) = if portuguese {
            (starter.name_pt, starter.notes_pt)
        } else {
            (starter.name, starter.notes)
        };
        for (old_name, old_notes) in [
            (starter.name, starter.notes),
            (starter.name_pt, starter.notes_pt),
        ] {
            if (old_name, old_notes) == (target_name, target_notes) {
                continue;
            }
            conn.execute(
                "UPDATE template SET name = ?1, notes = ?2 WHERE name = ?3 AND notes = ?4;",
                params![target_name, target_notes, old_name, old_notes],
            )?;
        }
    }
    Ok(())
}
