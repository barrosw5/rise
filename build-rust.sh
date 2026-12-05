#!/usr/bin/env bash
# The same steps as build-rust.ps1, for Linux, macOS and Git Bash. The CI uses this one.
# Builds the Rust library for the phone, builds it for this computer (the bindings are
# generated from it) and generates the Kotlin bindings.
#
#   ./build-rust.sh              the phone only
#   ./build-rust.sh --emulator   also the Android emulator (x86_64), into the DEBUG folder only,
#                                so the release APK never carries it (the UI tests use this)

# Stop at the first error, on unset variables, and on a failure inside a pipe
set -euo pipefail

# Run from the rust folder, wherever the script is called from
cd "$(dirname "${BASH_SOURCE[0]}")/rust"

# Build the library for the phone
cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release

# Build the library for the emulator (only when asked)
if [ "${1:-}" = "--emulator" ]; then
    cargo ndk -t x86_64 -o ../app/src/debug/jniLibs build --release
fi

# Build the library for this computer (used to generate the bindings)
cargo build --release

# The file has a different name on each system
case "$(uname -s)" in
    Linux*) lib="librise_core.so" ;;
    Darwin*) lib="librise_core.dylib" ;;
    MINGW* | MSYS* | CYGWIN*) lib="rise_core.dll" ;;
    *) echo "Unknown system: $(uname -s)" >&2; exit 1 ;;
esac

# Generate the Kotlin bindings
cargo run --features=uniffi/cli --bin uniffi-bindgen -- \
    generate "target/release/$lib" --language kotlin --out-dir ../app/src/main/java
