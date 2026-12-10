#!/usr/bin/env bash
# Integration test for scripts/gland (ENC-503) in a throwaway repo.
# Run: bash scripts/test-gland.sh
# Asserts: Tier 0 lands direct; Tier 2 refused (exit 3); remote main
# only moves on the Tier 0 landing.
set -euo pipefail

SRC_ROOT="$(git rev-parse --show-toplevel)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

fail() { echo "FAIL: $*" >&2; exit 1; }

git init --bare -q "$WORK/remote.git"
git clone -q "$WORK/remote.git" "$WORK/repo" 2>/dev/null
cd "$WORK/repo"
git config user.email test@example.invalid
git config user.name Test
git checkout -q -b main

mkdir -p .github/actions/blast-radius contracts feature/chat/src/main/kotlin/ex
cp "$SRC_ROOT/.github/actions/blast-radius/classify.py" .github/actions/blast-radius/
cp "$SRC_ROOT/scripts/gland" scripts_gland_copy
mkdir -p scripts && mv scripts_gland_copy scripts/gland && chmod +x scripts/gland
cat > .github/agentflow.yml <<'YAML'
version: 1
harness_paths:
  - "contracts/**"
  - ".github/**"
tier2_paths:
  - "firestore.rules"
golden_paths:
  - "**/src/screenshotTestDebug/reference/**"
submodule_tier2_paths:
  - "third_party/agent_core"
submodule_paths:
  - "third_party/agent_core"
exported_api_modules:
  - "core/domain/"
YAML
printf 'public fun helper() { return 1 }\n' > feature/chat/src/main/kotlin/ex/Foo.kt
echo base > README.md
git add -A && git commit -qm "chore(base): seed test repo (ENC-900)"
git push -q origin main

export AGENTFLOW_GLAND_CHECKS_CMD=true

echo tweak >> README.md
scripts/gland --message "docs(readme): tweak wording (ENC-901)" > "$WORK/out0.txt" 2>&1 \
  || { cat "$WORK/out0.txt"; fail "tier0 landing refused"; }
grep -q "LANDED" "$WORK/out0.txt" || fail "tier0 output missing LANDED"
REMOTE0="$(git ls-remote origin refs/heads/main | awk '{print $1}')"
grep -q "$REMOTE0" "$WORK/out0.txt" || fail "remote main did not advance to landed sha"

echo tier2 > contracts/AGENTFLOW.md
set +e
scripts/gland --message "docs(contracts): sneak contract edit (ENC-902)" > "$WORK/out2.txt" 2>&1
CODE=$?
set -e
[ "$CODE" = "3" ] || { cat "$WORK/out2.txt"; fail "expected exit 3 for tier2, got $CODE"; }
REMOTE2="$(git ls-remote origin refs/heads/main | awk '{print $1}')"
[ "$REMOTE0" = "$REMOTE2" ] || fail "remote main moved on a refused tier2 landing"

echo "PASS: gland tier0 lands, tier2 refused, remote correct"