#!/usr/bin/env bash
# Copies Qualcomm QNN runtime libraries into local-image-gen-android assets/qnnlibs.
# QNN libs are loaded at runtime via dlopen from the app-private dir that
# QnnRuntimeBootstrap copies them to — they must NOT also live in jniLibs/
# (that duplicates ~221 MB of .so files into lib/arm64-v8a/ in the final APK).
# libcdsprpc.so is NOT copied — it must load from vendor via uses-native-library + System.loadLibrary.
# The shipped-set definition lives in scripts/qnn-libs.sh. Every expected library
# is required: a missing file (partial or wrong-version SDK) fails the sync
# instead of silently producing an APK whose QNN backend stays dark on-device.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JNILIBS_DIR="$ROOT/local-image-gen-android/src/main/jniLibs/arm64-v8a"
ASSETS_DIR="$ROOT/local-image-gen-android/src/main/assets/qnnlibs"

# shellcheck source=scripts/qnn-libs.sh
source "$ROOT/scripts/qnn-libs.sh"

# Discovery order and sources live in qnn_sdk_candidates (qnn-libs.sh,
# ENC-824 review); sync keeps its fallthrough semantics: first candidate
# that is an existing directory wins, completeness is enforced strictly
# by the copy below.
resolve_sdk() {
  local source dir
  while IFS=$'\t' read -r source dir; do
    if [[ -d "$dir" ]]; then
      echo "$dir"
      return 0
    fi
  done < <(qnn_sdk_candidates "" "" "")
  return 1
}

SDK="$(resolve_sdk)" || {
  echo "QNN SDK not found. Set QNN_SDK_ROOT or qnn.sdk.dir in local.properties." >&2
  exit 1
}

ANDROID_LIB="$SDK/lib/aarch64-android"
if [[ ! -d "$ANDROID_LIB" ]]; then
  echo "Missing $ANDROID_LIB (expected QAIRT Android libs)." >&2
  exit 1
fi

mkdir -p "$JNILIBS_DIR" "$ASSETS_DIR"

install_so() {
  local src="$1"
  if [[ ! -f "$src" ]]; then
    echo "Missing expected QNN library: $src" >&2
    return 1
  fi
  cp -f "$src" "$ASSETS_DIR/"
}

copy_sdk_libs() {
  local rel
  while read -r rel; do
    install_so "$SDK/$rel"
  done < <(qnn_sdk_lib_rel_paths)
}

remove_bundled_cdsp_rpc() {
  rm -f "$ASSETS_DIR/libcdsprpc.so"
}

remove_stale_jnilibs_copies() {
  # Remove QNN .so files left in jniLibs by older versions of this script
  # (they duplicated ~221 MB into lib/arm64-v8a/ in the APK).
  local stale=()
  local rel
  while read -r rel; do
    stale+=("$(basename "$rel")")
  done < <(qnn_sdk_lib_rel_paths)
  local removed=0
  for f in "${stale[@]}"; do
    if [[ -f "$JNILIBS_DIR/$f" ]]; then
      rm -f "$JNILIBS_DIR/$f"
      removed=$((removed + 1))
    fi
  done
  if [[ $removed -gt 0 ]]; then
    echo "Removed $removed stale QNN .so file(s) from jniLibs (deduplicated)."
  fi
}

copy_sdk_libs
remove_bundled_cdsp_rpc
remove_stale_jnilibs_copies

chmod 0755 "$ASSETS_DIR"/*.so 2>/dev/null || true

echo "Synced QNN libs from $SDK into $ASSETS_DIR."