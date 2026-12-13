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
# What it does: resolve an existing SDK through the shared candidate
# list in scripts/qnn-libs.sh (qnn_sdk_candidates), in precedence order:
# caller-exported QNN_SDK_ROOT, the --preset argument (release.yml passes
# vars.QNN_SDK_ROOT; override for a self-hosted runner with an SDK
# install), local.properties qnn.sdk.dir, a previously extracted SDK at
# the destination (only when its stamp matches the pinned version+SHA),
# and /opt/qcom/aistack/qairt/<version> (local dev machines; same
# fallback engine/CMakeLists.txt uses). Explicit choices (env/preset)
# fail closed when present-but-incomplete; discovered locations fall
# through. If no candidate yields a complete SDK, download the QAIRT
# Community zip, verify its SHA-256, and extract only what the build
# ships/needs: the runtime libraries defined in scripts/qnn-libs.sh
# plus the include/QNN headers the native build compiles against. The
# full SDK is 5.5 GB extracted; the subset is ~270 MB.
#
# The downloaded zip is kept in .ci-qairt-cache/ so release.yml can cache
# it across runs (its cache key is derived from the QAIRT_VERSION pin in
# scripts/native-deps-pins.sh, the single home for the bump).
#
# Output contract: the SDK root path is printed as the last stdout line.
# In CI the script also appends QNN_SDK_ROOT to $GITHUB_ENV so later
# steps (keystore local.properties mirroring, QNN sync, Gradle/CMake)
# pick it up unchanged.
#
# Usage: scripts/provision-qairt-sdk.sh [--preset <sdk-dir>] [--dest <dir>|<dest-dir>]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/qnn-libs.sh
source "$ROOT/scripts/qnn-libs.sh"

# QAIRT_VERSION / QAIRT_SHA256 come from the shared pin file (ENC-824
# review): scripts/native-deps-pins.sh is the only place to bump them,
# and release.yml derives its cache key from the same pin.
# shellcheck source=scripts/native-deps-pins.sh
source "$ROOT/scripts/native-deps-pins.sh"
QAIRT_URL="https://softwarecenter.qualcomm.com/api/download/software/sdks/Qualcomm_AI_Runtime_Community/All/${QAIRT_VERSION}/v${QAIRT_VERSION}.zip"

preset=""
dest=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    # Guard on argument count, not emptiness: release.yml always passes
    # --preset, with an empty string when vars.QNN_SDK_ROOT is unset;
    # that is a valid "no preset" invocation (ENC-826). The ${2:?...}
    # form rejects empty values too and must not be used here.
    --preset)
      if [[ $# -lt 2 ]]; then echo "--preset needs a value" >&2; exit 1; fi
      preset="$2"; shift 2 ;;
    --dest)
      if [[ $# -lt 2 ]]; then echo "--dest needs a value" >&2; exit 1; fi
      dest="$2"; shift 2 ;;
    -h|--help) echo "Usage: $0 [--preset <sdk-dir>] [--dest <dir>|<dest-dir>]" >&2; exit 0 ;;
    --*) echo "Unknown option: $1" >&2; exit 1 ;;
    *) dest="$1"; shift ;;
  esac
done
DEST="${dest:-${RUNNER_TEMP:-$ROOT/.ci-qairt}/qairt/$QAIRT_VERSION}"
ZIP_CACHE_DIR="$ROOT/.ci-qairt-cache"
ZIP_PATH="$ZIP_CACHE_DIR/v${QAIRT_VERSION}.zip"
LOCAL_SDK="/opt/qcom/aistack/qairt/$QAIRT_VERSION"

verify_sdk() {
  local sdk="$1"
  local missing=0
  local rel
  while read -r rel; do
    if [[ ! -f "$sdk/$rel" ]]; then
      echo "Missing expected QNN library: $sdk/$rel" >&2
      missing=1
    fi
  done < <(qnn_sdk_lib_rel_paths)
  for rel in "${QNN_REQUIRED_HEADERS[@]}"; do
    if [[ ! -f "$sdk/$rel" ]]; then
      echo "Missing expected QNN header: $sdk/$rel" >&2
      missing=1
    fi
  done
  return "$missing"
}

# The extraction stamp is only trusted when its recorded version AND
# zip SHA-256 match the current pin (ENC-824 review), so a destination
# extracted for an older SDK is re-extracted instead of silently reused
# under the new version string.
stamp_matches() {
  local sdk="$1"
  local stamp="$sdk/.enclave-qairt-provision-stamp"
  [[ -f "$stamp" ]] || return 1
  local stamped_version stamped_sha
  stamped_version="$(sed -n '1p' "$stamp")"
  stamped_sha="$(sed -n '2p' "$stamp")"
  [[ "$stamped_version" == "$QAIRT_VERSION" && "$stamped_sha" == "$QAIRT_SHA256" ]]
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

# Resolve through the shared candidate list (qnn_sdk_candidates in
# scripts/qnn-libs.sh). Per-source failure semantics (ENC-824 review):
# env and preset are explicit caller choices, so an existing-but-
# incomplete directory there is fatal; discovered locations
# (local.properties, stamped destination, local install) fall through
# to the next candidate, and ultimately to the download below.
while IFS=$'\t' read -r source candidate; do
  case "$source" in
    env)
      if use_existing "$candidate" "QNN_SDK_ROOT env"; then exit 0; fi
      echo "::error::QNN_SDK_ROOT is set to $candidate but it is not a complete QAIRT SDK (see missing files above); refusing to fall back silently." >&2
      exit 1
      ;;
    preset)
      if [[ -d "$candidate" ]]; then
        if use_existing "$candidate" "preset (--preset / vars.QNN_SDK_ROOT)"; then exit 0; fi
        echo "::error::Preset QAIRT SDK (--preset) at $candidate is not complete (see missing files above); refusing to fall back silently." >&2
        exit 1
      fi
      echo "::warning::Preset QAIRT SDK (--preset) $candidate does not exist on this runner; falling through to the next candidate / pinned download." >&2
      ;;
    local-properties)
      if use_existing "$candidate" "local.properties qnn.sdk.dir"; then exit 0; fi
      echo "::warning::local.properties qnn.sdk.dir ($candidate) is not a complete QAIRT SDK; falling through." >&2
      ;;
    dest)
      if stamp_matches "$candidate" && use_existing "$candidate" "previously extracted SDK"; then exit 0; fi
      ;;
    local-install)
      # Gated on the core library so an empty/partial directory at that
      # path falls through silently instead of printing missing files.
      if [[ -f "$candidate/lib/aarch64-android/libQnnHtp.so" ]] && use_existing "$candidate" "local install"; then exit 0; fi
      ;;
  esac
done < <(qnn_sdk_candidates "$preset" "$DEST" "$LOCAL_SDK")

# No candidate yielded a complete SDK: download, checksum-verify, and
# extract the pinned Community SDK.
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
while read -r rel; do
  patterns+=("qairt/$QAIRT_VERSION/$rel")
done < <(qnn_sdk_lib_rel_paths)
# Headers: explicit subdirectory patterns BEFORE the broad pattern, so
# extraction does not depend on wildcard-recursion semantics alone for
# the HTP/System headers the native build includes by path (ENC-824
# review). Order matters: Info-ZIP unzip reports a pattern as
# "not matched" (exit 11) when an earlier pattern already claimed all
# its files, so the broad QNN/* pattern must come last.
patterns+=(
  "qairt/$QAIRT_VERSION/include/QNN/HTP/*"
  "qairt/$QAIRT_VERSION/include/QNN/System/*"
  "qairt/$QAIRT_VERSION/include/QNN/*"
)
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
