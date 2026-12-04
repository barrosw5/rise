uniffi::setup_scaffolding!();

// Each module lives in the file with the same name
pub mod backup;
pub mod balance;
pub mod catalog;
pub mod consistency;
pub mod db;
pub mod exercise_settings;
pub mod model;
#[cfg(test)]
mod perf;
pub mod progress;
pub mod rules;
pub mod share;
pub mod starter;
pub mod stats;
pub mod strength;
pub mod templates;
pub mod translations;

#[uniffi::export]
pub fn greeting(name: String) -> String {
    format!("Hey {name}, ready to train?")
}
