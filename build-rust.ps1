param(
    # Also build the library for the Android emulator on the PC (x86_64). It goes into the
    # DEBUG folder only, so the release APK never carries it. Used by screenshots.ps1 and the
    # UI tests: the phone itself only needs arm64-v8a.
    [switch]$Emulator
)

# Stop if a PowerShell command fails
$ErrorActionPreference = "Stop"

# Run from the rust folder, wherever the script is called from
Push-Location "$PSScriptRoot\rust"
try {
    # Build the library for the phone
    cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release
    if ($LASTEXITCODE -ne 0) { throw "Android build failed" }

    # Build the library for the emulator (only when asked)
    if ($Emulator) {
        cargo ndk -t x86_64 -o ../app/src/debug/jniLibs build --release
        if ($LASTEXITCODE -ne 0) { throw "Emulator build failed" }
    }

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
