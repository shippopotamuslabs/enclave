#!/usr/bin/env bash
# Compute the base..HEAD range for the chomp-range-review caller
# (ENC-532, contracts/AGENTFLOW.md S8).
#
# Push events carry github.event.before (passed in as BEFORE): a
# real, reachable, ancestor sha is the range base. The zero sha
# (and schedule events, which have no before) fall back to the
# verified ref, ancestor-checked. Any diverged, unreachable, or
# missing-verified case fails loudly (exit 1) instead of silently
# narrowing the range. Writes base=/head= to $GITHUB_OUTPUT.

set -euo pipefail

ZERO_SHA="0000000000000000000000000000000000000000"
HEAD_SHA="$(git rev-parse HEAD)"

fail() {
  echo "::error::$1" >&2
  exit 1
}

require_ancestor() {
  local sha="$1" subject="$2"
  if ! git merge-base --is-ancestor "$sha" "$HEAD_SHA"; then
    fail "$subject ($sha) is not an ancestor of HEAD ($HEAD_SHA); refusing diverged range-review range"
  fi
}

if [ -n "${BEFORE:-}" ] && [ "${BEFORE}" != "$ZERO_SHA" ]; then
  if ! git cat-file -e "${BEFORE}^{commit}" 2>/dev/null; then
    fail "push before (${BEFORE}) is not a reachable commit in this checkout; refusing to silently narrow the range-review range"
  fi
  require_ancestor "$BEFORE" "push before"
  BASE="$BEFORE"
else
  VERIFIED="$(git ls-remote origin refs/heads/verified | awk '{print $1}')"
  if [ -z "$VERIFIED" ]; then
    fail "verified ref missing; cannot compute the range-review range (refusing to silently narrow to HEAD~1)"
  fi
  git fetch origin "refs/heads/verified:refs/remotes/origin/verified"
  require_ancestor "$VERIFIED" "verified"
  BASE="$VERIFIED"
fi

{
  echo "base=$BASE"
  echo "head=$HEAD_SHA"
} >> "${GITHUB_OUTPUT:?GITHUB_OUTPUT is not set}"
echo "range review range: $BASE..$HEAD_SHA"
