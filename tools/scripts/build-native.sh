#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Builds calotype-ffi for arm64 Android and generates its Kotlin bindings:
#   android/shared/native/src/main/jniLibs/arm64-v8a/libcalotype_ffi.so
#   android/shared/native/build/generated/uniffi/...   (git-ignored)
#   android/shared/native/build/generated/licences/licences/rust.json: the shipped crates' licences
# Needs the Rust toolchain from core/rust-toolchain.toml, cargo-ndk, cargo-about and the NDK in
# docs/VERSIONS.md.
set -euo pipefail
root="$(git rev-parse --show-toplevel)"
ndk_version="${NDK_VERSION:-30.0.16248370}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_HOME:-$HOME/Android/Sdk}/ndk/$ndk_version}"
[ -d "$ANDROID_NDK_HOME" ] || { echo "NDK not found at $ANDROID_NDK_HOME"; exit 1; }
command -v cargo-ndk >/dev/null || { echo "cargo-ndk missing: cargo install cargo-ndk --locked"; exit 1; }
command -v cargo-about >/dev/null || { echo "cargo-about missing: cargo install cargo-about --locked --features cli"; exit 1; }

native="$root/android/shared/native"
cd "$root/core"
# UniFFI reads its metadata from the library's symbols: build unstripped, generate the bindings,
# then strip only the copy that goes into the app.
# The pipeline version names the exact build (records, re-develop): "0.8.0+git.<hash>".
export CALOTYPE_GIT_HASH="$(git rev-parse --short HEAD)$(git diff --quiet HEAD -- core || echo -dirty)"
CARGO_PROFILE_RELEASE_STRIP=false cargo ndk -t arm64-v8a -P 31 -o "$native/src/main/jniLibs" build --release -p calotype-ffi
lib="target/aarch64-linux-android/release/libcalotype_ffi.so"
rm -rf "$native/build/generated/uniffi"
cargo run -q -p calotype-ffi --features bindgen --bin uniffi-bindgen -- \
  generate --library "$lib" --language kotlin --out-dir "$native/build/generated/uniffi"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
  "$native/src/main/jniLibs/arm64-v8a/libcalotype_ffi.so"
# Licences of the crates in the library, for the app's Open-source licences screen (ADR-0017).
licences="$native/build/generated/licences/licences"
mkdir -p "$licences"
about_json="$(mktemp)"
cargo about generate --format json -m crates/calotype-ffi/Cargo.toml --fail -o "$about_json"
python3 "$root/tools/scripts/rust-licences.py" "$about_json" "$licences/rust.json"
rm -f "$about_json"
echo "native library: $(du -h "$native/src/main/jniLibs/arm64-v8a/libcalotype_ffi.so" | cut -f1)"
echo "bindings: $(find "$native/build/generated/uniffi" -name '*.kt' | sed "s|$root/||")"
