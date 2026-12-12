# AGENTFLOW.md

Governing contract for how changes land. Where a ticket and this contract
disagree, this contract wins and the ticket is updated. Amendments commissioned
by the user land like any other change under §§1–2 — including this file,
which is exempt from harness Tier 2 (§1). Enclave is personal/sideloaded
(`AGENTS.md` §3: no Play lane, ever); AgentFlow is the full workflow for that
scope. Machine-readable tier data lives in `.github/agentflow.yml`: the
contract explains, the data file decides.

## 1. Tiers and classification

Classification is deterministic only: changed paths (`.github/agentflow.yml`),
exported-symbol diffs, submodule pins. No model judgment tiers a change; the
classifier (`.github/actions/blast-radius`) runs pre-push in the landing
wrapper, on PRs, and on push to `main`. Mixed changes take the highest tier
any part reaches. There is no CODEOWNERS file — the path lists are classifier
input, not ownership routing.

| Tier | Shape | Landing |
|---|---|---|
| 0 | Internal single-module logic, no exported-symbol change; test-only outside `core/support/testing`; docs | Direct push to `main` via `scripts/gland`. No PR. |
| 1 | Exported-symbol changes in core:domain/UI; new composables; feature behavior; submodule/included-build touches (minimum) | Direct push via `scripts/gland`. No PR. |
| 2 | Room schema/migrations; firestore/storage rules; functions auth/entitlement/billing keys; BYOK/credential code; UniFFI bindings, agent_core/docgen_core API or pin bumps; harness set; `release.yml` | PR only. Wrapper refuses direct push and routes to PR. |

The **harness set** is every path where an agent edits its own grading
machinery (`AGENTS.md`, `CLAUDE.md`, `contracts/**`, `.github/**`,
`detekt-rules/**`, `config/**`, version catalog, `core/support/testing/**`,
landing/binding scripts — exact list in the data file, which is itself
Tier 2). Two exceptions: purely additive `core/support/testing/` changes
(new fake files only) classify by normal rules (typically Tier 1; modifying/
deleting fixtures stays Tier 2), and `contracts/AGENTFLOW.md` itself
classifies like any other change (typically Tier 0). Screenshot goldens
arriving with the UI source they depict inherit that change's tier; only a
standalone golden re-record is Tier 2.

## 2. Land-gate composition

`land-gate` (ci.yml) aggregates its own workflow's jobs (`always()` + needs
verification via the trusted-base gate script — head edits to the gate cannot
no-op it). Composition by path:

- **Tier 2 PR:** required checks on `main` are `pr-title` (separate workflow)
  and `land-gate`. `land-gate` requires blast-radius, static-analysis, and
  unit-tests; screenshot/functions/Rust/agent-assemble legs are required on
  push to `main` and optional (path-gated) on PRs. On PRs static-analysis
  requires detekt and accepts lint skipped; on push it requires both.
  ktlint is **not** a gate (advisory formatting only). Classification failure
  verdicts Tier 2, never a waiver. A Tier 2 PR merges on green required
  checks — Chomp never gates a PR (§5).
- **Tier 0/1 PR (opened anyway):** classifier runs from the trusted base sha;
  on a Tier 0/1 verdict the gate legs skip and `land-gate` passes by exemption.
- **Tier 0/1 direct push:** no PR, so no required check evaluates; the wrapper
  is the pre-push gate and the full post-merge suite the backstop. This
  residual risk is accepted explicitly: the wrapper is cooperative (a plain
  `git push` by a named writer can bypass it), path-restricting push rulesets
  are unavailable on this public repo (and would block Tier 2 PR-branch pushes
  anyway), so detection is server-side by design — classifier labels every
  push, main-red alerts (§4), `verified`/release contain red (not green
  mis-tiered) landings.
- **Push to `main`** always runs the full suite (all legs plus assembles),
  regardless of tier; there is no up-to-date requirement, so collisions
  between landings surface post-merge and fix forward. Quarantined tests
  (§4) are excluded from gate legs.

**Activation prerequisite.** Direct landing (§3) is inactive until the flip is
recorded on ENC-501 naming the server-side enforcement in effect — either
(a) a path-restricting push ruleset (requires private visibility: a decision
for the user, not this contract) or (b) the detection backstop above,
explicitly accepted. Until recorded, every change lands by PR regardless of
tier. The flip is ordered: snapshot protection first, prove `land-gate` green
under old rules, then remove the PR requirement.

## 3. Direct landing (Tier 0/1, once activated)

`scripts/gland` is the only pre-land gate: (1) classify pending commits —
Tier 2 refuses and routes to PR; (2) run CI-aligned affected checks locally;
(3) commit via the operator's local step (`type(scope): subject (ENC-X)`) and
push to `main`; (4) move the ticket to Merged with a comment carrying the
landed sha (PR automations don't fire on pushes; the landing agent owns it).
No drain window or hour-of-day rule.

## 4. `verified`, main-red, quarantine

**`verified`** is a CI-moved ref (humans don't push it; ruleset: CI app only,
no force-push/deletion). On push to `main`, `advance-verified` moves it to a
commit only when that run's `land-gate` **and** `assemble-release-gate`
succeeded (or the quarantine carve-out applies). CodeQL (weekly) is not in
this gate. Semantics: "`verified` at C = last completed push run for a tree
at/before C passed" — queued/superseded intermediate trees may never be
validated individually; a pass validates the combined tree. `verified` never
advances on red (carve-out aside) and is the only release input (§6).

**Main-red:** a completed-and-failed push-to-`main` CI run fails the Main Red
workflow visibly, naming commit + failed jobs. Nothing automated beyond the
signal: no bisect, ticket, auto-revert, or reopen. Recovery is same-day
human/agent decision — fix forward or revert by hand. Cancelled runs
(superseded by newer push) are not failures.

**Flake quarantine:** `.github/agentflow-quarantine.json` names each
quarantined test with its fix ticket. Listed tests are excluded from gate
legs on every event; the nightly `quarantine-sidecar` job runs them
non-blocking and attributes failures to their entries/tickets in the log.
Any non-quarantined failure is real (§§ above). Listing/unlisting is Tier 2.

## 5. Chomp review

On `main` only, once per landing — never on PRs at any tier. On push, the
range-review workflow reviews the pushed first-parent non-merge range
(squash landings are single-parent and reviewed in the same pass; a
merge-only push has zero findings); a weekly sweep re-runs
`verified`..HEAD so failed-push landings are still reviewed. Async and
non-blocking: no verify loop, no finding gates the landed commit. Each
finding files one Enclave ticket at severity-mapped priority (Critical→Urgent,
High→High, Medium→Medium, Low→Low), verbatim finding + landing sha/range,
related to the ticket named by the landing commit when present; the filer
dedups by fingerprint (landing sha + file + rule, any state).

## 6. Linear lifecycle and release

Landing ≠ validation; tickets move twice.

| Event | Move | By |
|---|---|---|
| Work starts | → In Progress | agent |
| PR opened with `Fixes ENC-X` (Tier 2 path) | → In Review | Linear automation |
| Tier 0/1 direct push lands | In Progress → Merged + sha comment | landing agent (§3) |
| Tier 2 PR merges | → Merged (landed, unvalidated) | Linear automation |
| `verified` advances past landing | Merged → Verified | advance-verified; until a `Verified` Linear state exists, automation comments "verified at <sha>" and stays at Merged |
| Main-red on landing | no automated move; fix-forward/manual revert decides | — |
| Chomp finding | new ticket (§5); landed ticket unaffected | Chomp filer |
| Release cut from `verified` + sideloaded | parent only → Partially Deployed/Deployed/Released | manual (user) |

Sub-issues stop at Verified; deploy/release states are parent-only and manual.
Traceability without a PR: direct-landing commit subjects keep
`type(scope): subject (ENC-X)`; PRs keep the closing-magic-word rule.

**Release:** `release.yml` builds from the `verified` ref itself, whichever
ref dispatched it — dispatch always ships the newest verified commit and
never refuses (unverified commits simply aren't checked out). No certification
jobs in the release run: the green push run that advanced `verified` is the
proof; device soak is the nightly job on `main`. Promotion is manual sideload
only; emergency fixes land through normal tiers and ship once verified. There
is no fast track around `verified`.

**Rollback:** the pre-AgentFlow ruleset snapshot is recorded on ENC-501.
Reverting means re-applying that protection, deleting the `verified`
ruleset, disabling the land-gate requirement, and reverting the machinery;
record the decision on ENC-497.