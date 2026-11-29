# Stop if a PowerShell command fails
$ErrorActionPreference = "Stop"

# Run from the rust folder, wherever the script is called from
Push-Location "$PSScriptRoot\rust"
try {
    # Build the library for the phone
    cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release
    if ($LASTEXITCODE -ne 0) { throw "Android build failed" }

    # Build the library for the PC (used to generate the bindings)
    cargo build --release
    if ($LASTEXITCODE -ne 0) { throw "Host build failed" }

    # Generate the Kotlin bindings
    cargo run --features=uniffi/cli --bin uniffi-bindgen -- generate target/release/rise_core.dll --language kotlin --out-dir ../app/src/main/java
    if ($LASTEXITCODE -ne 0) { throw "Binding generation failed" }
}
finally {
    Pop-Location
}