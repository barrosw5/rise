use rusqlite::{Connection, params};
use serde::Deserialize;
use std::collections::HashMap;

// Portuguese from Portugal: the name and the instructions of the catalogue exercises.
// The JSON is: exercise id -> { "name": ..., "instructions": [...] }
const PORTUGUESE: &str = include_str!("../data/pt/exercises.pt.json");

#[derive(Debug, Deserialize)]
struct Translation {
    name: String,
    instructions: Vec<String>,
}

// Copies the translations into the database, so a search can look at them with SQL.
// The table is created here (and not in a numbered migration) because it is only a copy of
// the bundled file: it is rewritten every time the app opens, so updates to the file arrive.
pub fn seed_translations(conn: &mut Connection) -> Result<(), rusqlite::Error> {
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS exercise_translation (
             exercise_id TEXT NOT NULL REFERENCES exercise(id) ON DELETE CASCADE,
             language TEXT NOT NULL,
             name TEXT NOT NULL,
             instructions TEXT NOT NULL,
             PRIMARY KEY (exercise_id, language)
         );",
    )?;

    let translations: HashMap<String, Translation> = serde_json::from_str(PORTUGUESE)
        .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;

    let tx = conn.transaction()?;
    {
        // The WHERE EXISTS skips ids that are not in the catalogue (the foreign key would fail)
        let mut stmt = tx.prepare_cached(
            "INSERT OR REPLACE INTO exercise_translation (exercise_id, language, name, instructions)
             SELECT ?1, 'pt', ?2, ?3 WHERE EXISTS (SELECT 1 FROM exercise WHERE id = ?1);",
        )?;
        for (id, translation) in &translations {
            let instructions = serde_json::to_string(&translation.instructions)
                .map_err(|e| rusqlite::Error::ToSqlConversionFailure(Box::new(e)))?;
            stmt.execute(params![id, translation.name, instructions])?;
        }
    }
    tx.commit()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::catalog::list_exercises;

    fn translations() -> HashMap<String, Translation> {
        serde_json::from_str(PORTUGUESE).expect("the Portuguese file should be valid JSON")
    }

    #[test]
    fn every_translation_matches_a_catalogue_exercise_step_by_step() {
        let catalogue = list_exercises().expect("catalogue");
        let by_id: HashMap<&str, usize> = catalogue
            .iter()
            .map(|e| (e.id.as_str(), e.instructions.len()))
            .collect();

        for (id, translation) in translations() {
            let steps = by_id
                .get(id.as_str())
                .unwrap_or_else(|| panic!("{id} is not in the catalogue"));
            assert_eq!(
                translation.instructions.len(),
                *steps,
                "{id}: a different number of steps than the English text"
            );
            assert!(!translation.name.trim().is_empty(), "{id}: empty name");
        }
    }

    fn search(store: &crate::db::RiseStore, query: &str, language: &str) -> Vec<String> {
        store
            .search_exercises(
                query.to_string(),
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                vec![],
                language.to_string(),
            )
            .expect("search")
            .into_iter()
            .map(|e| e.id)
            .collect()
    }

    #[test]
    fn exercises_come_in_the_chosen_language_with_english_as_the_fallback() {
        let store = crate::db::RiseStore::open_in_memory().expect("open");
        let pt = store
            .get_exercise("3_4_Sit-Up".to_string(), "pt".to_string())
            .expect("pt");
        assert_eq!(pt.name, "Abdominal 3/4");
        assert!(pt.instructions[0].starts_with("Deita-te"));
        assert_eq!(pt.instructions.len(), 5);

        let en = store
            .get_exercise("3_4_Sit-Up".to_string(), "en".to_string())
            .expect("en");
        assert_eq!(en.name, "3/4 Sit-Up");
        assert!(en.instructions[0].starts_with("Lie down"));

        // A language without translation shows the English text
        let other = store
            .get_exercise("3_4_Sit-Up".to_string(), "fr".to_string())
            .expect("fr");
        assert_eq!(other.name, "3/4 Sit-Up");
    }

    #[test]
    fn search_finds_both_names_and_ignores_accents_and_case() {
        let store = crate::db::RiseStore::open_in_memory().expect("open");
        let id = "Alternating_Deltoid_Raise".to_string(); // "Elevação alternada dos deltoides"

        assert!(search(&store, "elevacao alternada", "pt").contains(&id));
        assert!(search(&store, "ELEVAÇÃO ALTERNADA", "pt").contains(&id));
        // The English name still works while the app is in Portuguese
        assert!(search(&store, "alternating deltoid", "pt").contains(&id));
        // In English, the Portuguese name does not match
        assert!(!search(&store, "elevacao alternada", "en").contains(&id));
        // Empty search returns everything, in either language
        assert!(search(&store, "", "pt").len() >= 800);
    }

    #[test]
    fn custom_exercises_have_no_translation_and_keep_their_name() {
        let store = crate::db::RiseStore::open_in_memory().expect("open");
        let id = store
            .create_custom_exercise(crate::model::NewExercise::simple(
                "Meu Exercício",
                crate::rules::LogType::RepsOnly,
                vec![],
            ))
            .expect("create");
        let ex = store.get_exercise(id, "pt".to_string()).expect("get");
        assert_eq!(ex.name, "Meu Exercício");
    }

    // Becomes the rule once every exercise is translated
    #[test]
    #[ignore = "enable when the translation of the catalogue is complete"]
    fn every_catalogue_exercise_has_a_portuguese_translation() {
        let done = translations();
        let missing: Vec<String> = list_exercises()
            .expect("catalogue")
            .into_iter()
            .filter(|e| !done.contains_key(&e.id))
            .map(|e| e.id)
            .collect();
        assert!(
            missing.is_empty(),
            "{} missing, e.g. {:?}",
            missing.len(),
            &missing[..missing.len().min(5)]
        );
    }
}
