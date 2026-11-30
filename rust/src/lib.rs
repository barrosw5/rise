uniffi::setup_scaffolding!();

// Each module lives in the file with the same name
pub mod catalog;
pub mod model;
pub mod rules;
pub mod db;

#[uniffi::export]
pub fn greeting(name: String) -> String {
    format!("Hey {name}, ready to train?")
}
