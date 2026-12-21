#!/usr/bin/env bash
# Build all Enclave native libraries (Rust UniFFI, CMake/QNN, KleidiAI llama) and
# produce a signed release APK.
#
# Usage:
#   ./scripts/master-build.sh [options]
#
# Options:
#   --skip-rust            Skip agent/docgen/classifier Rust binding regeneration
#   --skip-diffusion-deps  Skip cloning MNN/tokenizers diffusion third-party sources
#   --skip-qnn             Skip Qualcomm QNN jniLibs sync (local SDXL QNN won't work)
#   --skip-kleidiai        Skip KleidiAI llama jniLibs preparation (libc++_shared.so sync)
#   --help                 Show this help text
#
# Prerequisites:
#   - Android SDK + NDK (see local.properties sdk.dir)
#   - Rust toolchain (cargo)
#   - JDK 21 (build/compile toolchain; test JVM launcher stays on JDK 25 per ENC-617)
#   - Release signing: .keystore/enclave_keystore.jks and RELEASE_* keys in local.properties
#   - Optional: qnn.sdk.dir or QNN_SDK_ROOT for local-image-gen QNN runtime libs
#
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$PROJECT_ROOT"

SKIP_RUST=0
SKIP_DIFFUSION_DEPS=0
SKIP_QNN=0
SKIP_KLEIDIAI=0

usage() {
  sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-rust) SKIP_RUST=1 ;;
    --skip-diffusion-deps) SKIP_DIFFUSION_DEPS=1 ;;
    --skip-qnn) SKIP_QNN=1 ;;
    --skip-kleidiai) SKIP_KLEIDIAI=1 ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
  shift
done

log() {
  echo ""
  echo "==> $*"
}

die() {
  echo "ERROR: $*" >&2
  exit 1
}

resolve_android_home() {
  if [[ -n "${ANDROID_HOME:-}" ]]; then
    return 0
  fi
  local props="$PROJECT_ROOT/local.properties"
  if [[ -f "$props" ]]; then
    ANDROID_HOME="$(grep -E '^sdk\.dir=' "$props" | head -1 | cut -d= -f2- | tr -d '\r' | sed 's/\\:/:/g' | sed 's/\\\\/\\/g')"
    export ANDROID_HOME
  fi
  [[ -n "${ANDROID_HOME:-}" ]] || die "ANDROID_HOME is unset and sdk.dir is missing from local.properties"
}

ndk_host_prebuilt() {
  case "$(uname -s)" in
    Linux) echo "linux-x86_64" ;;
    Darwin)
      if [[ "$(uname -m)" == "arm64" ]]; then
        echo "darwin-arm64"
      else
        echo "darwin-x86_64"
      fi
      ;;
    *) die "Unsupported host OS for NDK toolchain detection: $(uname -s)" ;;
  esac
}

check_prerequisites() {
  log "Checking prerequisites"
  command -v cargo >/dev/null 2>&1 || die "cargo not found on PATH"
  command -v java >/dev/null 2>&1 || die "java not found on PATH"
  [[ -x "$PROJECT_ROOT/gradlew" ]] || die "gradlew is missing or not executable"
  resolve_android_home

  local ks="$PROJECT_ROOT/.keystore/enclave_keystore.jks"
  [[ -f "$ks" ]] || die "Release keystore not found at $ks"

  local props="$PROJECT_ROOT/local.properties"
  [[ -f "$props" ]] || die "local.properties not found"
  for key in RELEASE_STORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD; do
    grep -qE "^${key}=" "$props" || die "Missing $key in local.properties (required for :app:assembleRelease)"
  done
}

build_rust_bindings() {
  log "Building Rust UniFFI bindings (agent, docgen, classifier)"
  "$SCRIPT_DIR/build-agent-bindings.sh"
  "$SCRIPT_DIR/build-docgen-bindings.sh"
  "$SCRIPT_DIR/build-classifier-bindings.sh"
}

setup_diffusion_deps() {
  log "Ensuring local-image-gen diffusion native third-party sources"
  "$SCRIPT_DIR/setup-enclave-diffusion-deps.sh"
}
sync_qnn_libs() {
  log "Syncing Qualcomm QNN runtime libraries (optional)"
  if "$SCRIPT_DIR/sync-qnn-jniLibs.sh"; then
    echo "QNN jniLibs synced."
  else
    echo "WARN: QNN sync failed or SDK not configured; local SDXL QNN generation may not work at runtime." >&2
  fi
}

build_kleidiai_llama_jni_libs() {
  log "Syncing llama jniLibs libc++_shared.so from pinned NDK"
  local llama_dir="$PROJECT_ROOT/llama-android"
  local jni_libs_dir="$llama_dir/src/main/jniLibs/arm64-v8a"
  # The repo's single NDK pin (ENC-579)
  local ndk_version
  ndk_version="$(sed -n 's/^enclave\.ndkVersion=//p' "$PROJECT_ROOT/gradle.properties")"
  local host_prebuilt
  host_prebuilt="$(ndk_host_prebuilt)"
  local ndk_lib_dir="$ANDROID_HOME/ndk/$ndk_version/toolchains/llvm/prebuilt/$host_prebuilt/sysroot/usr/lib/aarch64-linux-android"

  [[ -d "$ANDROID_HOME/ndk/$ndk_version" ]] || die "NDK $ndk_version not installed (required by llama-android)"
  [[ -f "$ndk_lib_dir/libc++_shared.so" ]] || die "libc++_shared.so not found under $ndk_lib_dir"

  rm -rf "$jni_libs_dir"
  mkdir -p "$jni_libs_dir"
  cp "$ndk_lib_dir/libc++_shared.so" "$jni_libs_dir/"
  echo "Copied libc++_shared.so"
}
build_native_android_modules() {
  log "Building CMake native Android modules (release)"
  ./gradlew \
    :llama-android:assembleRelease \
    :whisper-android:assembleRelease \
    :local-image-gen-android:assembleRelease \
    --no-daemon
}

build_app_release() {
  log "Building signed release APK"
  ./gradlew :app:assembleRelease --no-daemon

  local apk_dir="$PROJECT_ROOT/app/build/outputs/apk/release"
  if [[ -d "$apk_dir" ]]; then
    echo ""
    echo "Release APK output:"
    find "$apk_dir" -name '*.apk' -print
  fi
}

main() {
  echo "Enclave master build (native + release APK)"
  echo "Project root: $PROJECT_ROOT"

  check_prerequisites

  if [[ "$SKIP_RUST" -eq 0 ]]; then
    build_rust_bindings
  else
    log "Skipping Rust binding regeneration (--skip-rust)"
  fi

  if [[ "$SKIP_DIFFUSION_DEPS" -eq 0 ]]; then
    setup_diffusion_deps
  else
    log "Skipping diffusion third-party setup (--skip-diffusion-deps)"
  fi

  if [[ "$SKIP_QNN" -eq 0 ]]; then
    sync_qnn_libs
  else
    log "Skipping QNN jniLibs sync (--skip-qnn)"
  fi

  if [[ "$SKIP_KLEIDIAI" -eq 0 ]]; then
    build_kleidiai_llama_jni_libs
  else
    log "Skipping KleidiAI llama jniLibs preparation (--skip-kleidiai)"
  fi

  build_native_android_modules
  build_app_release

  echo ""
  echo "Master build complete."
}

main "$@"
