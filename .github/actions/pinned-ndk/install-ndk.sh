#!/usr/bin/env bash
# Install Android NDK side-by-side packages from checksum-verified zips
# (ENC-578). Called by the pinned-ndk composite with its zip cache
# directory, which actions/cache restores before and saves after.
#
#   install-ndk.sh <zip-cache-dir> <ndk-version>...
#
# Per version:
#   1. Already installed (source.properties Pkg.Revision matches): skip.
#   2. Cached zip whose sha256 matches ndk-checksums.txt: cache hit.
#   3. Otherwise download from dl.google.com with curl retries and
#      re-download on a checksum mismatch, so a truncated or corrupt
#      zip never reaches unzip (the 2026-12-10 sdkmanager ZipException
#      flakes).
#   4. Unzip into $ANDROID_HOME/ndk/<version>, flattening the zip's
#      android-ndk-r<NN>/ top-level directory.
# sdkmanager is never called for the NDK.
set -euo pipefail

if [ "$#" -lt 1 ]; then
  echo "usage: $0 <zip-cache-dir> <ndk-version>..." >&2
  exit 2
fi

CACHE_DIR=$1
shift
CHECKSUMS="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/ndk-checksums.txt"
BASE_URL=${NDK_BASE_URL:-https://dl.google.com/android/repository}
DOWNLOAD_ATTEMPTS=${NDK_DOWNLOAD_ATTEMPTS:-3}
: "${ANDROID_HOME:?ANDROID_HOME must point at the Android SDK}"

mkdir -p "$CACHE_DIR" "$ANDROID_HOME/ndk"

sha256_of() { sha256sum "$1" | cut -d' ' -f1; }

lookup() {
  # Prints "<zip> <sha256>" for version $1, or fails.
  awk -v v="$1" '$1 == v { print $2, $3; found = 1 } END { exit !found }' "$CHECKSUMS"
}

installed_revision() {
  # Pkg.Revision without a pre-release suffix: beta zips record e.g.
  # 27.0.11718014-beta1 for the sdkmanager package 27.0.11718014.
  local props="$ANDROID_HOME/ndk/$1/source.properties"
  [ -f "$props" ] || return 0
  sed -n 's/^Pkg\.Revision *= *\([^ -]*\).*/\1/p' "$props"
}

fetch_verified() {
  # $1=version $2=zip $3=expected sha256. Leaves a verified zip in the cache.
  local version=$1 zip=$2 want=$3 path="$CACHE_DIR/$2" got attempt
  if [ -f "$path" ]; then
    got=$(sha256_of "$path")
    if [ "$got" = "$want" ]; then
      echo "pinned-ndk: NDK $version cache hit ($zip, sha256 ok), skipping download"
      return 0
    fi
    echo "::warning::pinned-ndk: cached $zip failed its sha256 check (got $got), discarding and re-downloading"
    rm -f "$path"
  fi
  for attempt in $(seq 1 "$DOWNLOAD_ATTEMPTS"); do
    echo "pinned-ndk: NDK $version cache miss, downloading $zip (attempt $attempt/$DOWNLOAD_ATTEMPTS)"
    rm -f "$path.part"
    if curl -fsSL --retry 5 --retry-all-errors --retry-delay 5 \
      --connect-timeout 30 -o "$path.part" "$BASE_URL/$zip"; then
      got=$(sha256_of "$path.part")
      if [ "$got" = "$want" ]; then
        mv "$path.part" "$path"
        echo "pinned-ndk: NDK $version downloaded and verified (sha256 $want)"
        return 0
      fi
      echo "::warning::pinned-ndk: downloaded $zip failed its sha256 check (got $got, want $want)"
    else
      echo "::warning::pinned-ndk: download of $zip failed"
    fi
  done
  rm -f "$path.part"
  echo "::error::pinned-ndk: could not get a verified $zip after $DOWNLOAD_ATTEMPTS attempts"
  return 1
}

install_zip() {
  # $1=version $2=zip. Unzips into $ANDROID_HOME/ndk/<version>.
  local version=$1 zip=$2 dest="$ANDROID_HOME/ndk/$1" stage top
  stage=$(mktemp -d "$ANDROID_HOME/ndk/.stage-$version.XXXXXX")
  unzip -q "$CACHE_DIR/$zip" -d "$stage"
  top=$(find "$stage" -mindepth 1 -maxdepth 1 -type d -name 'android-ndk-*' | head -n 1)
  [ -n "$top" ] || { echo "::error::pinned-ndk: $zip has no android-ndk-* top-level directory"; return 1; }
  rm -rf "$dest"
  mv "$top" "$dest"
  rm -rf "$stage"
  local revision
  revision=$(installed_revision "$version")
  if [ "$revision" != "$version" ]; then
    echo "::error::pinned-ndk: $zip installed revision '$revision', expected $version"
    return 1
  fi
  echo "pinned-ndk: NDK $version installed at $dest"
}

for version in "$@"; do
  if [ "$(installed_revision "$version")" = "$version" ]; then
    echo "pinned-ndk: NDK $version already installed at $ANDROID_HOME/ndk/$version, skipping"
    continue
  fi
  if ! entry=$(lookup "$version"); then
    echo "::error::pinned-ndk: no checksum for NDK $version; add its zip name and sha256 to $CHECKSUMS"
    exit 1
  fi
  read -r zip sha <<<"$entry"
  fetch_verified "$version" "$zip" "$sha"
  install_zip "$version" "$zip"
done
