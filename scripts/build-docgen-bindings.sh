#!/bin/bash
set -e

# Configuration
ANDROID_API=34
TARGET_ARCH="aarch64-linux-android"

# Resolve paths
# SCRIPT_DIR is pocket-crew/scripts
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# PROJECT_ROOT is pocket-crew
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
# The repo's single NDK pin (ENC-579)
NDK_VERSION="$(sed -n 's/^enclave\.ndkVersion=//p' "$PROJECT_ROOT/gradle.properties")"
# RUST_ROOT is now the submodule path inside pocket-crew
RUST_ROOT="$PROJECT_ROOT/third_party/docgen_core"

ANDROID_HOME="${ANDROID_HOME:-$(grep '^sdk.dir=' "$PROJECT_ROOT/local.properties" | cut -d'=' -f2 | tr -d ' ')}"

if [ -z "$ANDROID_HOME" ]; then
    echo "ERROR: Cannot find ANDROID_HOME. Ensure local.properties exists in $PROJECT_ROOT"
    exit 1
fi

TOOLCHAIN="$ANDROID_HOME/ndk/$NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64"
export PATH="$TOOLCHAIN/bin:$PATH"

# Set environment variables for cargo
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOLCHAIN/bin/${TARGET_ARCH}${ANDROID_API}-clang"
# 16 KB page-size alignment (required for Android 15+ / Play policy; match build-agent-bindings.sh)
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 ${CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS:-}"
export AR="$TOOLCHAIN/bin/llvm-ar"

echo "Building docgen_core for $TARGET_ARCH from submodule $RUST_ROOT..."

# Build Rust library
cd "$RUST_ROOT"
cargo build --release --target "$TARGET_ARCH"

# Cargo places artifacts in the workspace target dir (superproject
# root), not $RUST_ROOT/target — resolve it instead of hardcoding.
TARGET_DIR="$(cargo metadata --format-version 1 --no-deps | python3 -c 'import json,sys; print(json.load(sys.stdin)["target_directory"])')"
LIBRARY_PATH="$TARGET_DIR/$TARGET_ARCH/release/libdocgen_core.so"

echo "Generating Kotlin bindings..."

# Generate Kotlin bindings using the config in the Android project
# uniffi-bindgen is a binary in the docgen_core crate
cargo run --release --bin uniffi-bindgen generate \
    --library "$LIBRARY_PATH" \
    --language kotlin \
    --out-dir "$PROJECT_ROOT/core/infrastructure/docgen/src/main/kotlin" \
    --config "$PROJECT_ROOT/core/infrastructure/docgen/uniffi.toml" \
    --no-format

# Copy .so to jniLibs
echo "Copying library to jniLibs..."
mkdir -p "$PROJECT_ROOT/core/infrastructure/docgen/src/main/jniLibs/arm64-v8a"
cp "$LIBRARY_PATH" \
    "$PROJECT_ROOT/core/infrastructure/docgen/src/main/jniLibs/arm64-v8a/"

JNI_LIB="$PROJECT_ROOT/core/infrastructure/docgen/src/main/jniLibs/arm64-v8a/libdocgen_core.so"
if ! readelf --program-headers --wide "$JNI_LIB" | awk '/ LOAD / { if ($NF != "0x4000") exit 1 } END { exit 0 }'; then
    echo "ERROR: $JNI_LIB is not 16 KB page-size aligned (expected LOAD Align 0x4000)."
    echo "Ensure CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS includes max-page-size=16384."
    exit 1
fi

echo "Android build and binding generation complete."
