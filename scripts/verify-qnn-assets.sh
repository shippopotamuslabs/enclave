#!/usr/bin/env bash
# Fails closed when a release APK lacks QNN runtime libraries that on-device
# generation needs, instead of shipping an APK whose QNN backend stays dark.
# Usage: scripts/verify-qnn-assets.sh <apk>
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=scripts/qnn-libs.sh
source "$ROOT/scripts/qnn-libs.sh"

apk="${1:?usage: verify-qnn-assets.sh <apk>}"
test -f "$apk"

# Guard the listing: unzip exits non-zero when no assets/qnnlibs entries match,
# which must report every required library as missing, not die silently.
listing="$(unzip -l "$apk" 'assets/qnnlibs/*' || true)"

missing=()
for lib in "${QNN_REQUIRED_APK_LIBS[@]}"; do
  if ! grep -q "assets/qnnlibs/$lib" <<< "$listing"; then
    missing+=("$lib")
  fi
done

if (( ${#missing[@]} > 0 )); then
  echo "::error::Release APK is missing QNN runtime libraries: ${missing[*]}. The QNN NPU backend would be dark on-device (ENC-766). Provision a QAIRT SDK on the runner (QNN_SDK_ROOT repository variable) so scripts/sync-qnn-jniLibs.sh can populate assets/qnnlibs, then rebuild." >&2
  exit 1
fi

echo "QNN runtime libraries present in release APK assets (${#QNN_REQUIRED_APK_LIBS[@]} required libraries found)."