# WORKFLOW.md

How changes land in this repo. This document replaced
`contracts/AGENTFLOW.md` on 2026-12-12 (ENC-717): the tier system,
the land-gate, and the `verified` ref are retired.

## 1. The merge rule

Every change lands through a pull request. A PR merges when:

- its own CI pipeline is green (the PR-path legs in
  `.github/workflows/ci.yml`), and
- its Chomp review has no unaddressed findings.

There is no requirement that the branch be up to date with `main`.
A PR merges as soon as its own checks pass, even if `main` moved
under it; collisions between PRs that both merged green surface on
`main`'s post-merge pipeline and are fixed forward. Direct pushes
to `main` are not a landing path.

PR titles follow the house format enforced by
`.github/workflows/pr-title.yml`: `type(scope): imperative subject
(KEY-123)`. Ticket and branch conventions live in `AGENTS.md` §4.

## 2. What runs where

- **On the PR:** unit-test legs for the touched areas, functions
  tests, detekt, lint aggregation (`static-analysis`), CPD clone
  detection (`cpd`, gating at the 70-token floor against the
  checked-in baseline `config/cpd-baseline.txt`, ENC-1057; the
  30-token low-floor report stays advisory), the
  native-lib freshness gate (a submodule pin change must ship its
  rebuilt `.so` in the same PR), the Rust/agent build legs when
  those paths change, and the Chomp PR review.
- **On push to `main`:** the full CI suite, unfiltered, validating
  the merged tree. A red push run fires the `main-red` signal
  workflow; fixing forward (or reverting by hand) is a human/agent
  decision on the day. Pushes that touch `functions/**`,
  `firebase.json`, or the deploy workflow itself also trigger
  `functions-deploy.yml` (ENC-1335), which deploys to
  `enclave-497101`: only the exports whose source files changed when
  that mapping is safe, otherwise every function. A failed deploy
  fails the push run on the merge commit.
- **Nightly (schedule in `ci.yml`):** the heavy legs —
  screenshot-tests, assemble-release-gate, assemble-debug, the
  emulator soak (`nightly-soak`), and the quarantine sidecar.
- **Weekly:** CodeQL (`codeql.yml`, Friday schedule) is the
  security-scanning signal. Findings surface as a failed scheduled
  run for triage. Dependency vulnerability scanning
  (`security-dependencies.yml`, ENC-951) runs in the same Friday
  window (02:00 UTC) and on PRs that change dependency manifests —
  never on unrelated PRs and never as a required gate. Scheduled
  findings fail that run and update one tracking issue; PR findings
  are advisory warnings in the run summaries. The secret sweep
  (`security-secrets.yml`, ENC-952) runs in the same Friday window
  (02:30 UTC) over full git history; findings likewise fail the
  scheduled run for triage (redacted rule/file:line summary + report
  artifact; rotate, purge history, force-push). It never gates a PR
  (no PR trigger). Push protection is the intended at-push control
  but is currently DISABLED pending the ENC-952 settings flip
  (manual; the API cannot enable it) — until then this sweep is the
  only control.

## 3. Quarantine

Tests that cannot pass on CI runners (e.g. they need an arm64
native library) are listed in `.github/agentflow-quarantine.json`. The
quarantine generator (`.github/scripts/agentflow_quarantine.py`) excludes
them from the gating legs; the nightly `quarantine-sidecar` job
runs them non-blocking and attributes failures to their entries.
The generator and the list are extracted from the trusted base sha
in CI, so a PR cannot quarantine its own failing tests out of its
gate run.

## 4. Release

`release.yml` is a manual `workflow_dispatch` pipeline that builds
`main` and produces the signed release APK. A functions merge
deploys automatically (`functions-deploy.yml`, ENC-1335); an app
merge releases nothing. `Deployed`/`Released` in Plane stay manual,
parent-only states (see `AGENTS.md` §4); the deploy workflow never
moves them. One exception, at Sean's direction
(ENC-1147): after the release job succeeds, the workflow's
plane-sweep job moves the items in the release's merged range from
Merged to Released (`.github/scripts/plane_release_sweep.py`).
The dispatch of the release is the manual act that authorizes the
move; `Deployed` stays manual.
