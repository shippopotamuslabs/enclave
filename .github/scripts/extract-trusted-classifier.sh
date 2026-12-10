#!/usr/bin/env bash
# Extract the trusted blast-radius classifier, its tests, and the
# tier config from a base sha into an output directory, using
# git show (objects only — head code is never executed).
# Usage: extract-trusted-classifier.sh <base-sha> <out-dir>
# Prints trusted=yes|no. Always exits 0; callers fail safe to tier 2
# when the answer is no.
set -uo pipefail
BASE_SHA="${1:?base sha required}"
OUT="${2:?output dir required}"
mkdir -p "$OUT"
trusted=yes
git show "$BASE_SHA:.github/actions/blast-radius/classify.py" > "$OUT/classify.py" 2>/dev/null || { trusted=no; rm -f "$OUT/classify.py"; }
git show "$BASE_SHA:.github/agentflow.yml" > "$OUT/agentflow.yml" 2>/dev/null || { trusted=no; rm -f "$OUT/agentflow.yml"; }
git show "$BASE_SHA:.github/actions/blast-radius/test_classify.py" > "$OUT/test_classify.py" 2>/dev/null || true
printf '%s' "$trusted"