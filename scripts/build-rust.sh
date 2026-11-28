#!/usr/bin/env bash
# Builds the Rust runtime for Android ABIs and regenerates Kotlin bindings.
# Prerequisites: rustup targets aarch64-linux-android + x86_64-linux-android,
# cargo-ndk, Android NDK (ANDROID_NDK_HOME), JDK on PATH for nothing (not needed here).
set -euo pipefail

cd "$(dirname "$0")/../rust"

echo "==> Rust unit tests"
cargo test --workspace

echo "==> Cross-compiling (arm64-v8a, x86_64)"
cargo ndk -t arm64-v8a -t x86_64 -o ../app/src/main/jniLibs build -p agentdroid-ffi --release

echo "==> Host build for metadata extraction"
cargo build -p agentdroid-ffi --release

echo "==> Generating Kotlin bindings"
rm -rf bindings
cargo run --bin uniffi-bindgen -- generate \
  --library target/release/agentdroid_ffi.dll \
  --language kotlin --out-dir ./bindings --no-format

echo "==> Copying bindings into app"
rm -rf ../app/src/main/java/uniffi
cp -r bindings/uniffi ../app/src/main/java/

echo "Done."
