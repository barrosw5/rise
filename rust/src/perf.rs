// Timing measurements for the slow screens. They are ignored by default (a timing is not a
// pass/fail result). Run them with:
//   cargo test --release perf -- --ignored --nocapture --test-threads=1
// The database is a real file, because the phone writes to flash and not to memory.
use crate::db::{RiseStore, migrate, seed_exercises};
use rusqlite::Connection;
use std::time::Instant;

fn temp_db(name: &str) -> String {
    let path = std::env::temp_dir().join(format!("rise_perf_{name}.db"));
    for suffix in ["", "-wal", "-journal", "-shm"] {
        let _ = std::fs::remove_file(format!("{}{suffix}", path.display()));
    }
    path.to_string_lossy().into_owned()
}

fn timed<T>(label: &str, f: impl FnOnce() -> T) -> T {
    let start = Instant::now();
    let out = f();
    println!(
        "{label:<48} {:>8.1} ms",
        start.elapsed().as_secs_f64() * 1000.0
    );
    out
}

fn search(store: &RiseStore, query: &str) -> usize {
    store
        .search_exercises(
            query.to_string(),
            vec![],
            vec![],
            vec![],
            vec![],
            vec![],
            vec![],
            "pt".to_string(),
        )
        .expect("search")
        .len()
}

#[test]
#[ignore]
fn perf_report() {
    let path = temp_db("report");

    println!();
    let store = timed("open: first time (migrate + seed everything)", || {
        RiseStore::open(path.clone()).expect("open")
    });
    drop(store);

    // What the app does on every launch after the first
    let store = timed("open: second time (database already full)", || {
        RiseStore::open(path.clone()).expect("open")
    });

    // The same steps the open does, one by one, on a database that is already full
    println!("pieces of the open, on a full database:");
    let mut conn = Connection::open(&path).expect("conn");
    timed("  migrate", || migrate(&conn).expect("migrate"));
    timed("  seed_exercises (parse JSON + 876 inserts)", || {
        seed_exercises(&mut conn).expect("seed")
    });
    timed("  seed_translations (parse JSON + 876 writes)", || {
        crate::translations::seed_translations(&mut conn).expect("translations")
    });
    timed("  seed_starter_templates", || {
        crate::starter::seed_starter_templates(&conn).expect("starters")
    });
    drop(conn);

    let n = timed("search: empty text (all exercises)", || search(&store, ""));
    println!("    -> {n} exercises");
    for _ in 0..3 {
        timed("search: empty text again", || search(&store, ""));
    }
    let n = timed("search: \"supino\"", || search(&store, "supino"));
    println!("    -> {n} exercises");
    timed("list templates", || store.list_templates().expect("list"));
    for label in [
        "localize (1st: renames the routines)",
        "localize (2nd: nothing to do)",
        "localize (3rd: nothing to do)",
    ] {
        timed(label, || {
            store
                .localize_starter_templates("pt".to_string())
                .expect("localize")
        });
    }
    timed("localize back to English (renames again)", || {
        store
            .localize_starter_templates("en".to_string())
            .expect("localize")
    });
}
