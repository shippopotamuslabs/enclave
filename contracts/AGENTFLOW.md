# AGENTFLOW.md
**Enclave — Agent-native landing contract (ENC-497)**

This is the governing contract for how changes land in this repository.
Where a ticket and this contract disagree, this contract wins and the
ticket is updated. If this contract is wrong, amend it in the open:
amendments Sean commissions land like any other change, under the
same tier rules (§§2–3) — the classifier decides, and a small
wording/process amendment is small.

Authorization: this contract was added at explicit user direction for
ENC-497/ENC-508 (Contract Waiver scoped to adding this file and to the
AGENTS.md §1/§3.7/§4 pointer amendments in ENC-508). Amended for
ENC-532 at explicit user direction (2026-12-10, parent design
CHOMP-84): the §8 Position B text and the §9 outcome row below
supersede ENC-505/CHOMP-82 (Contract Waiver scoped to the ENC-532
§8/§9 amendment). Amended for ENC-554 at explicit user direction
(2026-12-10, ENC-546 item 7): the quarantined-test Gradle sidecar
runs nightly in its own schedule-only job, while the
`quarantine-tests` generator tests and `--check` stay on PR/push
(Contract Waiver scoped to the ENC-554 §7 amendment). Amended for
ENC-553 at explicit user direction (2026-12-10, ENC-546 item 4):
`lintDebug` is push-only, so the §3 Tier 2 PR path requires
detekt via `static-analysis` and accepts lint skipped on PRs
(Contract Waiver scoped to the ENC-553 §3 amendment). Amended for
ENC-555 at explicit user direction (2026-12-10, ENC-546 item 2):
the §5 `verified` gate no longer requires CodeQL; advancement
gates on the CI `land-gate` + `assemble-release-gate` check-runs
and CodeQL runs weekly on schedule (Contract Waiver scoped to the
ENC-555 §5 amendment).
Amended for ENC-564 at explicit user direction
(2026-12-10, ENC-546 item 1 Wave 2 ruling CUT): ktlint is removed
from the §3 gate composition entirely (Contract Waiver scoped to
the ENC-564 §3 amendment).
Amended for ENC-566 at explicit user direction
(2026-12-10, ENC-546 item 11 Wave 2 ruling DEMOTE): main-red is
alert-only — §6 drops automated revert/reland/PR-fallback, and
the §3/§9 main-red mentions are updated to match (Contract Waiver
scoped to the ENC-566 §6 amendment and its §3/§9 ripples).

Enclave is a personal, non-production app (AGENTS.md §3.6: sideloaded,
no Play lane, ever). AgentFlow is the full workflow for that scope, not
a pilot. Its pre-AgentFlow rollback path is the ruleset snapshot
recorded on ENC-501; see §11.

---

## 1. The four planes

A pull request conflates four jobs. AgentFlow splits them:

1. **Contract governance (upstream).** Spec alignment happens before
   code: `contracts/` plus the machine-readable tier data in
   `.github/agentflow.yml` (ENC-500). The contract explains; the data
   file decides. Reviewers and agents read the contract, machines read
   the data file, and only the data file is consumed by the classifier.
2. **Optimistic landing on tip (Tier 0/1).** Small, contained changes
   push directly to `main`. There is no PR and no merge click. Land
   first, verify on the merged tree, fix forward if verification
   disagrees.
3. **Asynchronous verification on `main`.** Every push to `main` runs
   the full suite (ENC-493 foundation: PR lane is the fast
   path-filtered gate; push to `main` runs everything plus assembles;
   branch up-to-date requirement is off; cross-change collisions are
   caught post-merge and fixed forward). The `verified` ref (§5) is
   the output of this plane.
4. **Tier 2 synchronous gate.** High-blast-radius changes keep the
   pre-land gate: PR, `pr-title` + `land-gate` required checks, and
   human review. Only this plane is synchronous, because only this
   plane's mistakes are expensive to undo. Chomp is not part of this
   gate: it reviews once on `main` after landing (§8).

## 2. Tiers

Classification is deterministic only: changed paths (from
`.github/agentflow.yml`), exported-symbol diffs, and submodule pins.
No model judgment decides a tier. The classifier
(`.github/actions/blast-radius`, ENC-499) runs pre-push in the landing
wrapper (ENC-503), on PRs, and on push to `main`. Mixed changes take
the highest tier any part of the change reaches. There is no
CODEOWNERS file: Sean is the only human, and the path list is data for
the classifier, not an ownership construct.

| Tier | Shape | Landing |
|---|---|---|
| **0** | Internal single-module logic with no exported-symbol change; test-only outside `core/testing`; docs | Direct push to `main` via the landing wrapper. No PR. |
| **1** | Exported-symbol changes in `core:domain`/`core:ui`; new composables; feature-module behavior changes; submodule or included-build touches (minimum tier) | Direct push to `main` via the landing wrapper. No PR. |
| **2** | Room migrations/schema; `firestore.rules`/`storage.rules`; `functions/` auth and key handling; BYOK/credential code; UniFFI generated bindings, agent_core public API, or submodule pin bumps; anything in the harness set; `release.yml` | PR only. The landing wrapper refuses a direct push and routes the change to a PR. |

The **harness set** is every path where an agent would be editing its
own grading machinery, with two exceptions: purely additive changes
under `core/testing/` (new fake files, nothing modified or
deleted) are not harness Tier 2 and classify by the normal rules
below (typically Tier 1), while modifying or deleting existing
`core/testing/` fixtures stays Tier 2 (ENC-531); and this contract
file itself (`contracts/AGENTFLOW.md`) is not harness Tier 2
(ENC-587) — an amendment to it classifies like any other change
(§3), typically Tier 0 for a wording/process amendment, while
every other path under `contracts/` stays harness Tier 2. The
exact set lives in the data file
(`.github/agentflow.yml`, ENC-500), which is the single source of
truth for the exact path sets per tier and is itself Tier 2 by
construction, including the exact-path harness exemption for this
file just stated; this contract states the criterion only and does
not duplicate the list.

**Goldens refinement.** Screenshot goldens arriving with the UI source
change they depict inherit that change's tier. Only a standalone
golden re-record (no accompanying source change) is Tier 2.

## 3. Land-gate composition

`land-gate` is an aggregator job in ci.yml (ENC-501), following the
existing `static-analysis`/`unit-tests` aggregator pattern
(`always()` plus verification of its needs).

**Contract amendments are not a special path (ENC-587).** An
amendment Sean commissions to this contract classifies like any
other change (§2): a small wording/process amendment is Tier 0 and
lands directly (§4), and an amendment that touches anything the
classifier tiers higher takes that higher path. There is no
separate Tier 2 gate for amending this contract, and the rule
above stands unchanged: where a ticket and this contract
disagree, this contract wins.

- **Tier 2 PR path:** the gate is two required checks that bind
  only when a PR is opened. `land-gate` (ci.yml) aggregates ci.yml
  jobs only — a job can only `need` jobs in its own workflow — namely
  detekt (`static-analysis`) on the PR path, with `lintDebug`
  (`lint`) as a push-only leg (ENC-553): on PRs `static-analysis`
  requires detekt and accepts lint skipped; on push it requires
  both. ktlint is not part of the gate (ENC-564: cut 2026-12-10 —
  it ran with `ignoreFailures=true`, so it could never fail a job
  and bought no protection for its per-run cost; formatting stays
  an agent/code-review concern, not a CI gate). All affected
  unit-test legs (`unit-tests`), screenshot tests when UI paths
  changed, and functions/Rust legs when their paths changed.
  `pr-title` (pr-title.yml) is a separate workflow job and a separate
  required check, not a need of `land-gate`. Required checks on
  `main` for the PR path are `pr-title` and `land-gate`. There is no
  Chomp check on PRs (§8): a Tier 2 PR merges on green CI, and Chomp
  reviews the landed range on `main` once, afterwards.
- **Tier 0/1 PR path (opened anyway):** the trusted blast-radius
  classifier runs first (ci.yml `blast-radius`, extracting
  classifier+config from the base sha). On a Tier 0/1
  verdict the remaining PR checks are skipped — the land-gate legs —
  and `land-gate` passes by exemption:
  the same gate semantics as landing directly. Any classification
  failure verdicts Tier 2 (full gate), never a waiver. Push-to-`main`
  always runs the full suite regardless of tier.
- **Tier 0/1 direct-push path:** there is no PR, so no required check
  evaluates. Direct pushes are governed by the landing wrapper (§4)
  before the push and by the full post-merge suite (§5) after it.
  This softness is a documented design choice, stated here so it is
  never mistaken for an oversight: GitHub required checks only ever
  evaluate on PRs. Residual risk, stated plainly: the wrapper is a
  cooperative local gate and a plain `git push` by a repo writer can
  bypass it. The writers are the named operators (Sean and the CI
  app), and the classifier also runs on push to `main`, labeling
  every landing; a mis-tiered direct landing is detected post-hoc
  and alerted by main-red (§6; human revert/fix-forward). If that
  tree is green, `verified` can advance past it and it can become
  a release: verified/release gating contains red (broken)
  landings, not green mis-tiered ones. That residual risk is
  accepted explicitly here (see the activation prerequisite
  below); it is not claimed away. A true
  server-side pre-push refusal for Tier 2 paths is not expressible
  on this repository: GitHub push rulesets (`Restrict file paths`)
  apply only to private/internal repositories (this repo is public),
  and they govern every push to the repository — restricting Tier 2
  paths there would also block pushing the Tier 2 PR branch itself,
  breaking the PR path they are meant to protect. Branch rulesets'
  path-based required checks bind merges, not direct pushes.
  Detection-plus-alert (with human revert) is therefore the
  server-side backstop by
  design, not an oversight, and the wrapper refusal is the
  cooperative pre-push gate for the named operators.

  **Activation prerequisite (server-side enforcement).** Direct
  landing does not activate until the flip above is recorded on
  ENC-501, and that record must name the server-side Tier 2
  enforcement in effect: either (a) a push ruleset restricting
  Tier 2 paths — which requires private repository visibility plus
  a bypass actor for PR-branch pushes, a visibility decision for
  Sean that this programme does not make unilaterally — or (b) the
  detection-based backstop above (push-time classifier labeling +
  main-red alerting + human revert; verified/release gating
  contains red landings only, with green mis-tiered landings an
  explicitly accepted residual risk), explicitly accepted on
  ENC-501. Until the flip record names (a) or (b), the
  pre-flip pull-request requirement remains the server-side
  enforcement and no Tier 0/1 direct landing is permitted.
- **Quarantined tests** are defined in §7 (single definition:
  excluded from land-gate legs, run as a non-blocking sidecar).

The ruleset flip (ENC-501) is a deliberate, ordered step: snapshot
first, prove `land-gate` green under the old rules, then remove the
PR requirement from `main`. Nothing in the earlier steps flips it by
accident.

**Activation sequencing.** This contract describes the target state.
Direct landing (§4) and the flip are not active until the machinery
they rely on has merged: tier data and classifier (ENC-500/ENC-499),
land-gate (ENC-501), and the landing wrapper (ENC-503). Until the
flip is executed and recorded on ENC-501, every change lands by PR
under the pre-AgentFlow rules, regardless of tier.

## 4. Direct landing (Tier 0/1)

The landing wrapper (`scripts/gland`, ENC-503) is the only pre-land
gate for Tier 0/1 direct pushes, and it exists only after ENC-503
merges; before the ENC-501 flip (§3) no direct landing is permitted
at all:

1. Classify the pending commits with the blast-radius classifier.
   A Tier 2 verdict refuses the push and routes the change to a PR.
2. Run the CI-aligned affected-module checks locally
   (AGENTS.md §4).
3. Commit through the operator's local commit step and push to
   `main`. The wrapper is agnostic about how the local commit step
   works; it describes landing mechanics only.
4. Move the Linear ticket to Merged with a comment carrying the
   landed sha (§9). Linear's PR automations do not fire on pushes,
   so the landing agent owns this move.

There is no drain window and no hour-of-day rule for Tier 0/1:
a direct push has no merge click to schedule around, so Tier 0/1
land at any hour.

## 5. The `verified` ref

`verified` is a branch ref that CI moves and humans do not
(ENC-502).

- On push to `main`, after the full suite and screenshot tests pass
  for a commit, the `advance-verified` automation moves `verified`
  to that commit. It triggers on completion of the CI workflow for
  the push and gates on that run's CI check-runs for the same sha:
  only `land-gate` **and** `assemble-release-gate` conclusions of
  success advance the ref (or the §7 quarantine carve-out applies
  — a failed CI run wholly attributed to quarantined tests).
  Gating on both preserves the semantics below (a tree whose tests
  pass but whose release variant does not assemble must not
  advance). CodeQL is **not** part of this
  gate (ENC-555, ENC-546 item 2): it runs weekly on its Friday
  schedule as a standalone signal, so its wall time no longer sets
  the verified tail. A CodeQL failure on that schedule surfaces as
  a failed scheduled run for triage; it does not move `verified`
  backwards and does not block releases from the already-verified
  ref.
- Ruleset on `verified`: CI-app pushes only, no force-push, no
  deletion.
- Semantics: `verified` at commit C means "the last completed
  push-to-`main` run for a tree at or before C passed". `main` is the
  optimistic tip; `verified` is the last known-good point on it. The
  gap between them may contain several landings: a queued push run
  replaced by a newer push (or cancelled under the ci.yml main-push
  concurrency rule, ENC-502) never validates its intermediate tree
  individually, and a pass validates the combined tree at its commit,
  not each intermediate commit alone. Bisect-base reasoning (§6)
  must therefore treat the whole `verified..main` range as the
  candidate set, not a single landing.
- `verified` is the release input (§10) and the bisect base (§6).
  It does not advance on a red run, subject to the §7 quarantine
  carve-out.

## 6. Main-red

On failure of the push-to-`main` suite (ENC-504), alert-only
(ENC-567, ENC-546 item 11; demoted from automated revert
2026-12-10). Only completed-and-failed push runs trigger this;
runs cancelled because a newer push superseded them are not
failures (§5). The §7 quarantine carve-out applies here too.

1. Bisect the failed push range against `verified` and identify the
   offending commit. If no single commit is isolated — a
   cross-change collision where commits pass alone but fail
   combined, which the ENC-493 foundation explicitly anticipates —
   the whole interacting push range is the offender.
2. File a Linear ticket with the failure trace and the bisect
   result. Reopen the landed ticket to In Progress (§9); the
   landed ticket's fix-forward work proceeds from the new ticket.
   Main-red does **not** revert, re-land, or open a fallback PR:
   recovery is a human fix-forward (or manual revert) on `main` —
   cheap for the small direct landings this path serves — and
   `verified` does not advance past the red range until the suite
   is green again (§5), so release certification contains the
   blast radius in the meantime. (The former automated revert
   machinery was deleted because its only real firing,
   2026-12-10 run 48591363258, failed on both the direct-push and
   PR-fallback paths mid-incident, while a human fix-forward
   landed in ~31m; audit counts: 121 triggers / 120 skipped /
   1 firing / 0 successful reverts.)

Main-red is drilled with a deliberately breaking commit before it is
called done (ENC-507).

## 7. Flake quarantine

Known flakes must not block optimistic landing, and must not become
invisible either (ENC-498).

- A quarantine list file in the repo
  (`.github/agentflow-quarantine.json`, parsed as JSON) names each
  quarantined test; every entry names its fix ticket.
- Listed tests are excluded from land-gate legs on every event
  (ENC-528). The schedule-only `quarantine-sidecar` CI job runs
  them nightly as a non-blocking sidecar (`run_quarantined.py`,
  ENC-554) and attributes any failures to their entries and fix
  tickets in the job log, so they
  stay visible post-merge without reddening main, blocking
  `verified` advancement (§5), or triggering main-red (§6). The
  main-red quarantine guard remains as a backstop for a
  wholly-quarantined leg failure (e.g. exclusion-pattern drift)
  and reports those to the fix tickets on Linear. Any
  non-quarantined failure in the same run is a real failure under
  §§5–6.
- Each listed test has a named fix ticket. Listing or unlisting a
  test is a harness change and therefore Tier 2 (§2).
- The pre-AgentFlow baseline (median time-to-land, CI wall time per
  PR, red-main incidents over the prior two weeks) is recorded on
  ENC-498 for the closing report. It gates nothing.

## 8. Chomp review

- **On `main` only, once (ENC-586; supersedes ENC-505/CHOMP-82
  Position A and the Tier 0/1-only scope of ENC-532).** There is
  no Chomp review on PRs at any tier: a Tier 2 PR merges on green
  required checks (§3), and Tier 0/1 changes land directly (§4).
  On push to `main`, the caller in
  `.github/workflows/chomp-range-review.yml`
  (chomp-reviewer v2.5.0) runs the normal Chomp review — producers
  plus synthesis — over the pushed range, and a weekly schedule
  re-runs the caller over `verified`..HEAD as a catch-up sweep so
  a landing whose push run failed is reviewed instead of being
  excluded by the next push's base, with fingerprint dedup
  covering overlaps. It is async and non-blocking: the landing is
  already on `main`, there is no verify loop, and no finding can
  gate the landed commit. The range is filtered inside the
  reusable workflow to non-merge commits on the first-parent
  chain, so squash-merged PR landings — single-parent commits,
  like direct landings — are reviewed in that same pass; a
  merge-only push (a true merge commit carrying no first-parent
  change of its own) succeeds with zero findings. Each finding
  files one ticket
  in the Enclave team at severity-mapped priority (Critical →
  Urgent, High → High, Medium → Medium, Low → Low), carrying the
  verbatim finding, landing SHA/subject, range, and per-commit
  surface context, linked as related to a ticket named by the
  landing commit (§9); the landed ticket's own status is
  unaffected. The filer lives in the reusable workflow (CHOMP-86)
  and dedups by fingerprint (landing SHA + file + check/rule,
  searched in any state), so re-running the filer over the same
  findings — including overlapping ranges that re-file the same
  finding — never double-files.

## 9. Linear status lifecycle

Landing and validation are two different events, so tickets move
twice. `Merged` now means *landed on tip, unvalidated*.

| Event | Status move | Moved by |
|---|---|---|
| Agent starts work | Backlog/Todo → **In Progress** | agent |
| PR opened with `Fixes ENC-X` (Tier 2 path only) | → **In Review** | Linear GitHub automation |
| Tier 0/1 direct push lands on `main` | In Progress → **Merged**, comment carries the landed sha | landing agent (owning this move explicitly, because the automations do not fire on pushes) |
| Tier 2 PR lands on `main` | → **Merged** (= landed, not yet validated) | Linear automation on merge |
| `verified` advances past the landing commit | Merged → **Verified** | `advance-verified` automation (ENC-502). **Interim:** until the `Verified` workflow state exists in Linear (see below), the automation posts a "verified at <sha>" comment and leaves the ticket at Merged. |
| Main-red alerts on a failed landing (bisect + ticket; no automated revert, ENC-566) | Verified/Merged → **In Progress** (reopened), failure trace commented, linked fix ticket in Todo | main-red automation (ENC-504) |
| Chomp range-review finding on a landing | new ticket in the Enclave team at severity-mapped priority (Critical → Urgent, High → High, Medium → Medium, Low → Low), linked as related to the landed ticket when the landing commit names one; landed ticket unaffected; fixed forward like other post-merge findings | Chomp range-review filer (ENC-532, CHOMP-86) |
| Release cut from `verified` and sideloaded | parent only → Partially Deployed / Deployed / Released | manual, Sean |

- Sub-issues stop at Verified. Released stays a parent-only, manual
  milestone (AGENTS.md §3.6/§3.7).
- Traceability without a PR: direct-landing commit subjects keep the
  house format `type(scope): subject (ENC-X)`. This supersedes the
  older "commit messages do not link issues" rule for direct
  landings; PRs keep the closing-magic-word rule in their
  descriptions.
- **Verified-state dependency (recorded 2026-12-09 on ENC-508).**
  The ENC Linear team has no `Verified` state yet (Backlog, Todo,
  In Progress, In Review, Merged, Partially Deployed, Deployed,
  Released). Creating it (type: started, after Merged, before
  Partially Deployed) and auditing the GitHub→Linear automations
  against this table is browser work assigned on ENC-508. Until it
  exists, the interim comment behavior in the table above applies
  and is a known state, not a silent gap.

## 10. Release certification

Releases dispatch only from validated code. This section is gated
on ENC-506: until the `certify-ref` job merges, `release.yml` has no
verified check, and releases must not be dispatched from unverified
commits by operator rule. After ENC-506:

- `release.yml` refuses dispatch unless the dispatched ref (main or
  verified) is at or behind `verified`. A dispatch from an
  unverified commit fails with a clear message.
- Certification jobs run before packaging: Room upgrade-path tests
  extended to every prior release schema → current, and
  assemble-release-gate. The emulator soak pass runs in the
  scheduled nightly workflow on `main` (emulator tests are
  nightly-only, AGENTS.md §4), not in the release workflow.
- Promotion stays manual and Sean's (AGENTS.md §3.6 sideload model;
  no Play lane). Emergency fixes land on `main` through the normal
  tier rules, `verified` advances past them once the suite is green,
  and the release then dispatches from `verified` like any other —
  there is no release-branch cherry-pick path, because a cherry-picked
  commit is by construction not an ancestor of `verified` and could
  never pass the check above. Never fast-track around certification.

## 11. Rollback

The pre-AgentFlow ruleset snapshot is recorded verbatim on ENC-501
(that snapshot, not this contract, is the rollback path). To revert
the programme: re-apply the snapshotted protection, delete the
`verified` ruleset, disable the land-gate requirement, and revert
the AgentFlow machinery commits. Record the decision on ENC-497.

---

*Governing tickets: ENC-497 (programme), ENC-508 (this contract).
Machinery: ENC-498 (quarantine), ENC-499/ENC-500 (classifier and
path data), ENC-501 (land-gate and ruleset), ENC-502 (`verified`),
ENC-503 (direct landing), ENC-504 (main-red), ENC-505 + CHOMP-82
(Chomp repositioning), ENC-506 (release certification), ENC-507
(rollout verification).*