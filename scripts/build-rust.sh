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

# Host cdylib: .dll on Windows (Git Bash), .dylib on macOS, .so elsewhere.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) HOST_LIB=agentdroid_ffi.dll ;;
  Darwin) HOST_LIB=libagentdroid_ffi.dylib ;;
  *) HOST_LIB=libagentdroid_ffi.so ;;
esac

echo "==> Generating Kotlin bindings ($HOST_LIB)"
rm -rf bindings
mkdir -p bindings
pwd
ls -l "target/release/$HOST_LIB"
cargo run --bin uniffi-bindgen -- generate \
  --library "$PWD/target/release/$HOST_LIB" \
  --language kotlin --out-dir "$PWD/bindings" --no-format
echo "bindgen exit=$?"
find "$PWD/bindings" -maxdepth 4 -print | sort

echo "==> Copying bindings into app"
find bindings -maxdepth 3 -type f | sort
if [ -d bindings/uniffi/agentdroid_ffi ]; then
  SRC=bindings/uniffi
elif [ -d bindings/agentdroid_ffi ]; then
  SRC=bindings
else
  echo "unexpected uniffi-bindgen layout" >&2
  exit 1
fi
rm -rf ../app/src/main/java/uniffi
cp -r "$SRC" ../app/src/main/java/uniffi

echo "Done."
