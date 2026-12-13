#!/usr/bin/env bash
# ENC-720: print the maximum versionCode across all published releases.
#
# Every release created by .github/workflows/release.yml carries a
# latest.json asset whose versionCode is the code that shipped. The
# maximum (not the newest by publish date) is the install base a new APK
# must supersede: GitHub's /releases/latest/ resolves by publish date,
# so a later-published lower-code release, or deletion of the
# highest-code release, must not regress the derivation.
#
# Fails closed: any transport error, unexpected HTTP status, malformed
# latest.json, or a published release set with no readable latest.json
# at all exits nonzero, so the release aborts instead of shipping a
# guessed code. Prints 0 only when the repo has no published releases.
#
# Usage: resolve-version-code.sh [owner/repo]   (default $GITHUB_REPOSITORY)
# Requires: gh (authenticated via GH_TOKEN), curl, python3.
set -euo pipefail

repo="${1:-${GITHUB_REPOSITORY:?repository required (arg 1 or GITHUB_REPOSITORY)}}"

tags="$(gh api "repos/${repo}/releases?per_page=100" --paginate \
  --jq '.[] | select(.draft | not) | .tag_name')"

max=0
found=0
count=0
for tag in $tags; do
  count=$((count + 1))
  body="$(mktemp)"
  status="$(curl -sSL --retry 3 --retry-delay 2 --max-time 30 \
    -o "$body" -w '%{http_code}' \
    "https://github.com/${repo}/releases/download/${tag}/latest.json")" || {
      echo "::error::Failed to fetch latest.json for release ${tag}" >&2
      rm -f "$body"
      exit 1
    }
  case "$status" in
    200)
      code="$(python3 -c 'import json, sys; print(int(json.load(open(sys.argv[1]))["versionCode"]))' "$body")"
      if [ "$code" -gt "$max" ]; then max="$code"; fi
      found=$((found + 1))
      ;;
    404)
      # Release predates the latest.json contract; it carries no code
      # this derivation can read, so it does not move the maximum.
      ;;
    *)
      echo "::error::Unexpected HTTP ${status} fetching latest.json for release ${tag}" >&2
      rm -f "$body"
      exit 1
      ;;
  esac
  rm -f "$body"
done

if [ "$count" -gt 0 ] && [ "$found" -eq 0 ]; then
  echo "::error::${count} published release(s) exist but none has a readable latest.json; cannot establish the versionCode baseline" >&2
  exit 1
fi

echo "$max"
