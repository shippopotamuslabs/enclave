#!/usr/bin/env bash
# Provision the pinned Qualcomm AI Runtime (QAIRT) SDK for release builds.
#
# Why: ENC-766 made .github/workflows/release.yml fail closed when the QNN
# runtime libraries are absent from the APK, but those .so files are
# gitignored and GitHub-hosted runners ship no QAIRT install, so a clean
# checkout had no SDK to sync from and every release dispatch died at the
# QNN sync step. This script closes that hole the same way ENC-639
# provisions MNN: fetch a pinned dependency, verify it, fail closed if
# anything required is missing.
#
# What it does, in order:
#   1. QNN_SDK_ROOT already set and valid  -> use it (local dev shells).
#   2. QNN_SDK_ROOT_PRESET set and valid   -> use it (release.yml passes
#      vars.QNN_SDK_ROOT here; the override for a self-hosted runner that
#      already has an SDK install). A preset path that does not exist on
#      this runner warns and falls through to the download.
#   3. A previously extracted SDK at the destination -> reuse it.
#   4. /opt/qcom/aistack/qairt/<version>    -> use it (local dev machines;
#      same fallback engine/CMakeLists.txt uses).
#   5. Otherwise download the QAIRT Community zip, verify its SHA-256,
#      and extract only what the build ships/needs: the runtime libraries
#      defined in scripts/qnn-libs.sh plus the include/QNN headers the
#      native build compiles against. The full SDK is 5.5 GB extracted;
#      the subset is ~270 MB.
#
# The downloaded zip is kept in .ci-qairt-cache/ so release.yml can cache
# it across runs (bump that cache key when QAIRT_VERSION changes).
#
# Output contract: the SDK root path is printed as the last stdout line.
# In CI the script also appends QNN_SDK_ROOT to $GITHUB_ENV so later
# steps (keystore local.properties mirroring, QNN sync, Gradle/CMake)
# pick it up unchanged.
#
# Usage: scripts/provision-qairt-sdk.sh [dest-dir]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/qnn-libs.sh
source "$ROOT/scripts/qnn-libs.sh"

# Bump VERSION and SHA256 together. The version matches the local pin used
# by engine/CMakeLists.txt (QNN_DEFAULT_ROOT) and the diffusion harness
# scripts; the SHA256 is the published Community zip digest (ENC-824).
QAIRT_VERSION="2.47.0.260601"
QAIRT_SHA256="d3497e110eae82c35a9152a93c0a18bbede402aaf9faa7a97c8079eb0f522b01"
QAIRT_URL="https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/${QAIRT_VERSION}/v${QAIRT_VERSION}.zip"

DEST="${1:-${QAIRT_SDK_DEST:-${RUNNER_TEMP:-$ROOT/.ci-qairt}/qairt/$QAIRT_VERSION}}"
ZIP_CACHE_DIR="${QAIRT_CACHE_DIR:-$ROOT/.ci-qairt-cache}"
ZIP_PATH="$ZIP_CACHE_DIR/v${QAIRT_VERSION}.zip"
LOCAL_SDK="/opt/qcom/aistack/qairt/$QAIRT_VERSION"

verify_sdk() {
  local sdk="$1"
  local missing=0
  local name pair folder lib1 lib2 lib unsigned
  for name in "${QNN_CORE_LIBS[@]}" "${QNN_STUB_LIBS[@]}"; do
    if [[ ! -f "$sdk/lib/aarch64-android/$name" ]]; then
      echo "Missing expected QNN library: $sdk/lib/aarch64-android/$name" >&2
      missing=1
    fi
  done
  for pair in "${QNN_HEXAGON_PAIRS[@]}"; do
    IFS=: read -r folder lib1 lib2 <<< "$pair"
    unsigned="$sdk/lib/$folder/unsigned"
    for lib in "$lib1" "$lib2"; do
      if [[ ! -f "$unsigned/$lib" ]]; then
        echo "Missing expected QNN library: $unsigned/$lib" >&2
        missing=1
      fi
    done
  done
  if [[ ! -f "$sdk/include/QNN/QnnInterface.h" ]]; then
    echo "Missing QNN headers: $sdk/include/QNN/QnnInterface.h" >&2
    missing=1
  fi
  return "$missing"
}

publish_sdk() {
  local sdk="$1"
  export QNN_SDK_ROOT="$sdk"
  if [[ -n "${GITHUB_ENV:-}" ]]; then
    echo "QNN_SDK_ROOT=$sdk" >> "$GITHUB_ENV"
  fi
  if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
    echo "QAIRT SDK $QAIRT_VERSION provisioned at $sdk (ENC-824)." >> "$GITHUB_STEP_SUMMARY"
  fi
  echo "QAIRT SDK $QAIRT_VERSION available at $sdk"
  echo "$sdk"
}

use_existing() {
  local sdk="$1"
  local label="$2"
  if verify_sdk "$sdk"; then
    echo "Using existing QAIRT SDK ($label): $sdk"
    publish_sdk "$sdk"
    return 0
  fi
  return 1
}

# 1. Caller-exported QNN_SDK_ROOT (local shells, self-hosted runners).
if [[ -n "${QNN_SDK_ROOT:-}" ]]; then
  if use_existing "$QNN_SDK_ROOT" "QNN_SDK_ROOT env"; then
    exit 0
  fi
  echo "::error::QNN_SDK_ROOT is set to $QNN_SDK_ROOT but it is not a complete QAIRT SDK (see missing files above); refusing to fall back silently." >&2
  exit 1
fi

# 2. vars.QNN_SDK_ROOT override passed by release.yml.
if [[ -n "${QNN_SDK_ROOT_PRESET:-}" ]]; then
  if [[ -d "$QNN_SDK_ROOT_PRESET" ]]; then
    if use_existing "$QNN_SDK_ROOT_PRESET" "QNN_SDK_ROOT_PRESET (vars.QNN_SDK_ROOT)"; then
      exit 0
    fi
    echo "::error::QNN_SDK_ROOT_PRESET is set to $QNN_SDK_ROOT_PRESET but it is not a complete QAIRT SDK (see missing files above); refusing to fall back silently." >&2
    exit 1
  fi
  echo "::warning::QNN_SDK_ROOT_PRESET ($QNN_SDK_ROOT_PRESET) does not exist on this runner; downloading the pinned QAIRT SDK instead." >&2
fi

# 3. Previously extracted SDK at the destination (repeat local runs).
if [[ -f "$DEST/.enclave-qairt-provision-stamp" ]] && use_existing "$DEST" "previously extracted SDK"; then
  exit 0
fi

# 4. Local Qualcomm Software Center install (dev machines). Gated on
#    the core library so an empty/partial directory at that path falls
#    through to the download instead of printing 22 missing-file lines.
if [[ -f "$LOCAL_SDK/lib/aarch64-android/libQnnHtp.so" ]] && use_existing "$LOCAL_SDK" "local install"; then
  exit 0
fi

# 5. Download, checksum-verify, and extract the pinned Community SDK.
mkdir -p "$ZIP_CACHE_DIR"
verify_zip() {
  [[ -f "$ZIP_PATH" ]] && printf '%s  %s
' "$QAIRT_SHA256" "$ZIP_PATH" | sha256sum -c -
}
if ! verify_zip; then
  echo "Downloading QAIRT Community SDK $QAIRT_VERSION from $QAIRT_URL"
  rm -f "$ZIP_PATH"
  curl -fL --retry 3 -o "$ZIP_PATH" "$QAIRT_URL"
  if ! verify_zip; then
    echo "::error::QAIRT zip SHA-256 mismatch (expected $QAIRT_SHA256); refusing to extract an unverified SDK (ENC-824)." >&2
    rm -f "$ZIP_PATH"
    exit 1
  fi
fi

echo "Extracting QAIRT runtime libraries + QNN headers into $DEST"
extract_tmp="$(mktemp -d)"
trap 'rm -rf "$extract_tmp"' EXIT
patterns=()
name=""
for name in "${QNN_CORE_LIBS[@]}" "${QNN_STUB_LIBS[@]}"; do
  patterns+=("qairt/$QAIRT_VERSION/lib/aarch64-android/$name")
done
for pair in "${QNN_HEXAGON_PAIRS[@]}"; do
  IFS=: read -r folder lib1 lib2 <<< "$pair"
  patterns+=("qairt/$QAIRT_VERSION/lib/$folder/unsigned/$lib1")
  patterns+=("qairt/$QAIRT_VERSION/lib/$folder/unsigned/$lib2")
done
patterns+=("qairt/$QAIRT_VERSION/include/QNN/*")
unzip -q -o "$ZIP_PATH" "${patterns[@]}" -d "$extract_tmp"

rm -rf "$DEST"
mkdir -p "$(dirname "$DEST")"
mv "$extract_tmp/qairt/$QAIRT_VERSION" "$DEST"
printf '%s
%s
' "$QAIRT_VERSION" "$QAIRT_SHA256" > "$DEST/.enclave-qairt-provision-stamp"

if ! verify_sdk "$DEST"; then
  echo "::error::Extracted QAIRT SDK at $DEST is incomplete (see missing files above); refusing to continue (ENC-824)." >&2
  exit 1
fi

publish_sdk "$DEST"
