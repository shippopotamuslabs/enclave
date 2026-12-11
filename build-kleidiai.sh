#!/bin/bash
# Build script for KleidiAI llama JNI library (single NEON build, ENC-629)
#
# Usage: ./build-kleidiai.sh
#
# This script is OPTIONAL for development builds.
# For day-to-day development in Android Studio, just build normally.
# Run this script before creating a release/production build to refresh
# libc++_shared.so in llama-android jniLibs from the pinned NDK; the
# llama JNI library itself is built by CMake (single NEON variant).

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
LLAMA_ANDROID_DIR="$SCRIPT_DIR/llama-android"
JNI_LIBS_DIR="$LLAMA_ANDROID_DIR/src/main/jniLibs/arm64-v8a"

# Resolve ANDROID_HOME
ANDROID_HOME="${ANDROID_HOME:-$(grep "sdk.dir" "$SCRIPT_DIR/local.properties" | cut -d'=' -f2 | tr -d ' ')}"
if [ -z "$ANDROID_HOME" ]; then
    echo "ERROR: Cannot find ANDROID_HOME"
    exit 1
fi

# The repo's single NDK pin (ENC-579)
NDK_VERSION="$(sed -n 's/^enclave\.ndkVersion=//p' "$SCRIPT_DIR/gradle.properties")"
NDK_LIB_DIR="$ANDROID_HOME/ndk/$NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android"

echo "=========================================="
echo "KleidiAI Build"
echo "=========================================="

# =============================================================================
# STEP 1: Setup - Copy libc++_shared.so from NDK
# =============================================================================
echo ""
echo "[1/2] Copying libc++_shared.so from NDK..."
rm -rf "$JNI_LIBS_DIR"
mkdir -p "$JNI_LIBS_DIR"
cp "$NDK_LIB_DIR/libc++_shared.so" "$JNI_LIBS_DIR/"
echo "      -> libc++_shared.so"

# =============================================================================
# STEP 2: Build app (CMake builds the single llama-jni NEON library)
# =============================================================================
echo ""
echo "[2/2] Building app..."
./gradlew :app:assembleDebug --no-daemon -q
echo "      -> App built"

echo ""
echo "=========================================="
echo "Build Complete!"
echo "=========================================="
echo ""
echo "Libraries in $JNI_LIBS_DIR:"
ls -lh "$JNI_LIBS_DIR"
echo ""
echo "Next: APK is ready at app/build/outputs/apk/debug/app-debug.apk"
