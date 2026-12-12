#!/usr/bin/env bash
# Compute the range(s) for the chomp-range-review caller
# (ENC-532, contracts/AGENTFLOW.md S8).
#
# Push events carry github.event.before (passed in as BEFORE): a
# real, reachable, ancestor sha is the range base, and the push is
# reviewed as the single range it already is.
#
# The zero sha (and schedule events, which have no before) fall
# back to the verified ref, ancestor-checked. The fallback span is
# the weekly catch-up sweep, and it is emitted as ONE RANGE PER
# LANDING on the first-parent chain (each landing paired with its
# first parent), so the sweep reviews landings one at a time
# instead of as one verified..HEAD range (CHOMP-90). The reusable
# workflow filters each pair to its non-merge first-parent
# commits, so a true merge commit in the span degrades to a
# zero-finding no-op, exactly like a merge-only push.
#
# Any diverged, unreachable, or missing-verified case fails loudly
# (exit 1) instead of silently narrowing the range. Writes
# ranges=<json array of {base, head}> to $GITHUB_OUTPUT. A span of
# more than 256 landings is batched into at most 256 ranges (each
# batch covers consecutive landings end to end) so the caller's
# matrix stays under GitHub's 256-job limit.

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

emit_ranges() {
  # Alternating base/head arguments, in review order. More than
  # 256 pairs are batched: consecutive pairs are grouped so each
  # emitted range spans its group from the first pair's base to
  # the last pair's head, capping the matrix at 256 legs while
  # preserving full coverage.
  local -a flat=("$@")
  local total=$(( $# / 2 ))
  local group=1
  if [ "$total" -gt 256 ]; then
    group=$(( (total + 255) / 256 ))
  fi
  local json="[" i base head first=1
  for (( i = 0; i < total; i += group )); do
    base="${flat[$(( i * 2 ))]}"
    local last=$(( i + group - 1 ))
    if [ "$last" -ge "$total" ]; then last=$(( total - 1 )); fi
    head="${flat[$(( last * 2 + 1 ))]}"
    if [ "$first" -eq 1 ]; then first=0; else json+=","; fi
    json+="{\"base\":\"$base\",\"head\":\"$head\"}"
  done
  json+="]"
  echo "ranges=$json" >> "${GITHUB_OUTPUT:?GITHUB_OUTPUT is not set}"
  echo "range review ranges: $json"
}

if [ -n "${BEFORE:-}" ] && [ "${BEFORE}" != "$ZERO_SHA" ]; then
  if ! git cat-file -e "${BEFORE}^{commit}" 2>/dev/null; then
    fail "push before (${BEFORE}) is not a reachable commit in this checkout; refusing to silently narrow the range-review range"
  fi
  require_ancestor "$BEFORE" "push before"
  emit_ranges "$BEFORE" "$HEAD_SHA"
else
  VERIFIED="$(git ls-remote origin refs/heads/verified | awk '{print $1}')"
  if [ -z "$VERIFIED" ]; then
    fail "verified ref missing; cannot compute the range-review range (refusing to silently narrow to HEAD~1)"
  fi
  git fetch origin "+refs/heads/verified:refs/remotes/origin/verified"
  require_ancestor "$VERIFIED" "verified"
  LANDINGS="$(git rev-list --first-parent --reverse --parents "$VERIFIED..$HEAD_SHA")"
  PAIRS=()
  if [ -n "$LANDINGS" ]; then
    while read -r landing parent _rest; do
      PAIRS+=("$parent" "$landing")
    done <<< "$LANDINGS"
  fi
  emit_ranges "${PAIRS[@]}"
fi
