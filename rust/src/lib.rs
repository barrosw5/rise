uniffi::setup_scaffolding!();

#[uniffi::export]
pub fn greeting(name: String) -> String {
    format!("Hi {name}, nice to meet you")
}
