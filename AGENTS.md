# Agent Routing Contract — Enclave

Source of truth for agent instructions. `CLAUDE.md` and `GEMINI.md` only point here.
This file and `contracts/` are changed at the user's direction like any other
change: commissioning the work is the authorization.

## 1. Routing — read before writing code

Read every contract a task touches. Shared canon lives in the pinned gospels
submodule (`contracts/gospel/`); local contracts keep only Enclave differences.

| Task | Read |
|---|---|
| Landing anything (tiers, gate, `verified`, release, Linear lifecycle) | `contracts/AGENTFLOW.md` — single source, wins on conflict |
| Android architecture, modules, navigation, IME | gospel `ARCHITECTURE-GOSPEL.md`; local `contracts/ARCHITECTURE_RULES.md` |
| Kotlin/Compose style | gospel `CODE-STYLE-GOSPEL.md`; local `contracts/CODE_STYLE_RULES.md` |
| Room, repositories, mapping | `contracts/DATA_LAYER_RULES.md` |
| Inference, model lifecycle | `contracts/INFERENCE_RULES.md` |
| Theme, components, chat/input specs | gospel `PALETTE.md`, `PALETTE-LIGHT.md`, `COMPOSE-GOSPEL.md`, `BUTTON-SHAPE-GOSPEL.md`, `GLASS-BARS-GOSPEL.md`; local `contracts/UI_DESIGN_SPEC.md` |
| Tests | gospel `TESTING-GOSPEL.md`; local `contracts/UNIT_TESTING.md` |
| Telemetry / OTLP | `contracts/TELEMETRY_POLICY.md` |
| Desktop (Rust/Iced) | `contracts/DESKTOP_RULES.md`; gospel `RUST-ARCHITECTURE-GOSPEL.md` |
| Any user-facing copy | gospel `WUMBO-GOSPEL.md` (local stub: `contracts/VOICE_RULES.md`) |

Changing facts — versions, module lists, model rosters, thresholds, schemas,
CI composition — live in build files, exported schemas, runtime registrations,
and `.github/`. Contracts point at them; they do not copy them. Unfamiliar APIs:
verify against authoritative docs or resolved dependencies.

## 2. Repository map

- `app/` shell (DI, navigation host, entrypoints); `core/domain/` models+rules;
  `core/application/` use cases + `*Port` interfaces.
- `core/infrastructure/data|inference|agent|docgen|logging` implement ports
  (Room/sync/WorkManager; inference engines; UniFFI bridges; logging port).
- `core/presentation/ui/` shared Compose/theme; `core/support/testing/` fakes.
- `feature/*` chat, settings, history, download, studio, onboarding + inference/
  generation/moa worker services. `detekt-rules/` custom Detekt (JVM-only).
- `desktop/` Rust/Iced crates; `llama-android/`, `local-image-gen-android/` native
  wrappers; `third_party/whisper-android` composite included build.
- `functions/` Firebase TS. Vendored `third_party/*` native sources: don't edit
  routinely. Generated UniFFI bindings change only via `scripts/build-*-bindings.sh`.

## 3. Hard rules

- **Clean Architecture, zero tolerance (Android).** Dependencies inward to
  `:core:domain`; domain models never reach composables; ViewModels depend on
  use cases only; no `NavController` in composables/screens (graph registration
  exception: `ARCHITECTURE_RULES.md`). If asked for violating code, stop, name
  the contract and location, and don't generate it.
- **Smallest coherent change.** Report unrelated findings separately. When code
  and policy disagree, first classify: approved exception, debt, or stale docs —
  then act. Never disable checks, broaden suppressions, weaken assertions, or
  change expected outputs/goldens merely to make a check pass; file a sub-issue
  for debt instead.
- **Tests with production logic** (domain/data/inference, ViewModels,
  repositories, mappers, use cases, desktop crates): write/extend tests per the
  relevant contract; they must pass to complete. Styling/preview-only changes are
  exempt from new tests; theme/preview-matrix changes are not.
- **Schema lock.** No new tables/columns for transient UI state. Schema changes
  need explicit developer authorization.
- **Inference on-device first.** BYOK cloud providers are explicit user opt-in,
  isolated from on-device logic.
- **No Google Play, ever.** Personal/portfolio sideload only: no Play lanes,
  signing-for-distribution, or Test Lab store automation in CI or docs.

## 4. Linear and landing

Work items live in Linear team `ENC` (MCP in-session), not GitHub issues.
Ticket first: create if missing (`type::feature|bug|chore|polish`), set
**In Progress** when starting. One parent per feature; each chunk is a
sub-issue — never batch chunks into one change. Branch name comes from the
ticket (`gitBranchName`). PR descriptions carry `Fixes ENC-X` (moves to
In Review on open, Merged on merge — a merge is not a deploy); use
`Refs ENC-X` to link without moving. `Deployed/Released` are manual and
parent-only. Landing mechanics, tiers, and the status lifecycle:
`contracts/AGENTFLOW.md` only — don't restate them elsewhere.

PR titles (CI-enforced, squash subject): `type(scope): imperative subject (KEY-123)`,
lowercase, no trailing period. Types mirror Linear labels (`feature→feat`, `bug→fix`).

## 5. Completion

Run the narrowest checks covering the change (affected contract's Verification
section; CI job names in `.github/workflows/`). Evidence by change type:
logic → behavior tests; UI/theme → previews/screenshot goldens; Room →
schema+migration checks; inference → lifecycle tests; native bridges →
regenerated bindings + consumer compile; telemetry → consent/routing tests;
desktop → affected `cargo test`, Clippy, `cargo fmt --check`. Report gaps.

Skip during normal work: build outputs (`build/`, `.gradle/`, `target/`),
`functions/node_modules|lib`, vendored sources, binaries/models, planning logs.

## 6. Guides (optional, not contracts)

IDE setup, Android Studio bridge, and desktop capture recipes live in
`docs/tools/` (`android-studio-cli.md`, `pocket-crew-studio-bridge.md`,
`desktop-capture.md`). Use them when available; absence of Studio/tooling
never blocks Gradle/Cargo work — note it and continue.