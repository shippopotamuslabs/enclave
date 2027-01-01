# Shared Rust UniFFI bindings build for agent_core / classifier_core.
# Sourced, not executed, by build-agent-bindings.sh and
# build-classifier-bindings.sh (the thin wrappers keep those entry points
# stable for master-build.sh). The repo root is resolved from this file's
# own location, so wrappers stay one call each.

RUST_BINDINGS_SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUST_BINDINGS_PROJECT_ROOT="$(cd "$RUST_BINDINGS_SCRIPT_DIR/.." && pwd)"

# build_rust_bindings <rust-root> <library-name> <bindgen-config> <label> [extra bindgen args...]
# TARGET_ARCH may be overridden in the environment (default
# aarch64-linux-android); non-default arches skip bindgen so the checked-in
# Kotlin bindings are never touched.
build_rust_bindings() {
    local RUST_ROOT="$1"
    local LIBRARY_NAME="$2"
    local BINDGEN_CONFIG="$3"
    local LABEL="$4"
    shift 4
    local BINDGEN_EXTRA_ARGS=("$@")

    # Configuration
    local ANDROID_API=34
    # Override with TARGET_ARCH=x86_64-linux-android for emulator builds; the
    # default aarch64-linux-android path (bindgen + arm64-v8a output) is unchanged.
    TARGET_ARCH="${TARGET_ARCH:-aarch64-linux-android}"
    local ABI_DIR
    case "$TARGET_ARCH" in
        aarch64-linux-android) ABI_DIR="arm64-v8a" ;;
        x86_64-linux-android) ABI_DIR="x86_64" ;;
        *) echo "ERROR: unsupported TARGET_ARCH=$TARGET_ARCH (expected aarch64-linux-android or x86_64-linux-android)"; exit 1 ;;
    esac

    local PROJECT_ROOT="$RUST_BINDINGS_PROJECT_ROOT"
    # The repo's single NDK pin (ENC-579)
    local NDK_VERSION="$(sed -n 's/^enclave\.ndkVersion=//p' "$PROJECT_ROOT/gradle.properties")"

    local ANDROID_HOME="${ANDROID_HOME:-$(grep '^sdk.dir=' "$PROJECT_ROOT/local.properties" 2>/dev/null | cut -d'=' -f2 | tr -d ' ')}"

    if [ -z "$ANDROID_HOME" ]; then
        echo "ERROR: Cannot find ANDROID_HOME. Set ANDROID_HOME or add sdk.dir to local.properties"
        exit 1
    fi

    local TOOLCHAIN="$ANDROID_HOME/ndk/$NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64"
    export PATH="$TOOLCHAIN/bin:$PATH"

    local TARGET_ENV_PREFIX="$(echo "$TARGET_ARCH" | tr 'a-z-' 'A-Z_')"
    local LINKER_ENV="CARGO_TARGET_${TARGET_ENV_PREFIX}_LINKER"
    local RUSTFLAGS_ENV="CARGO_TARGET_${TARGET_ENV_PREFIX}_RUSTFLAGS"
    export "$LINKER_ENV=$TOOLCHAIN/bin/${TARGET_ARCH}${ANDROID_API}-clang"
    export "$RUSTFLAGS_ENV=-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 ${!RUSTFLAGS_ENV:-}"
    export AR="$TOOLCHAIN/bin/llvm-ar"

    echo "Building $LIBRARY_NAME for $TARGET_ARCH from $RUST_ROOT..."
    cd "$RUST_ROOT"
    cargo build --release --target "$TARGET_ARCH"

    # Cargo places artifacts in the workspace target dir (superproject
    # root), not $RUST_ROOT/target — resolve it instead of hardcoding.
    local TARGET_DIR="$(cargo metadata --format-version 1 --no-deps | python3 -c 'import json,sys; print(json.load(sys.stdin)["target_directory"])')"
    local LIBRARY_PATH="$TARGET_DIR/$TARGET_ARCH/release/lib${LIBRARY_NAME}.so"

    if [ "$TARGET_ARCH" = "aarch64-linux-android" ]; then
        echo "Generating Kotlin bindings..."
        mkdir -p "$PROJECT_ROOT/core/infrastructure/agent/src/main/kotlin"
        cargo run --release --bin uniffi-bindgen generate \
            --library "$LIBRARY_PATH" \
            --language kotlin \
            --out-dir "$PROJECT_ROOT/core/infrastructure/agent/src/main/kotlin" \
            --config "$BINDGEN_CONFIG" \
            "${BINDGEN_EXTRA_ARGS[@]}"
    else
        echo "Skipping Kotlin bindgen for $TARGET_ARCH (checked-in bindings stay untouched)."
    fi

    echo "Copying library to jniLibs..."
    mkdir -p "$PROJECT_ROOT/core/infrastructure/agent/src/main/jniLibs/$ABI_DIR"
    cp "$LIBRARY_PATH" \
        "$PROJECT_ROOT/core/infrastructure/agent/src/main/jniLibs/$ABI_DIR/"

    echo "$LABEL bindings build complete."
}
