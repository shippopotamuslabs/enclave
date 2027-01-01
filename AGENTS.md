# Agent Routing Contract — Enclave

Source of truth for agent instructions. `CLAUDE.md` and `GEMINI.md` only point here.
This file and `contracts/` are changed at the user's direction like any other
change: commissioning the work is the authorization.

## 1. Routing — read before writing code

Read every contract a task touches. Shared canon lives in the pinned gospels
submodule (`contracts/gospel/`): read its task router
(`contracts/gospel/AGENTS.md`) at the pin and combine the applicable routes
with the local contracts below for product requirements, exceptions, and
verification commands. Do not embed shared text; local contracts keep only
Enclave differences.

| Task | Read |
|---|---|
| Landing anything (PR workflow, CI gates, release, Plane lifecycle) | `contracts/WORKFLOW.md` — single source, wins on conflict |
| Android architecture, modules, navigation, IME | gospel `android/architecture.md`, `android/presentation.md`, `engineering/principles.md`; local `contracts/ARCHITECTURE_RULES.md` |
| Kotlin/Compose style | gospel `kotlin.md`, `android/compose.md`; local `contracts/CODE_STYLE_RULES.md` |
| Room, repositories, mapping | `contracts/DATA_LAYER_RULES.md` |
| Inference, model lifecycle | `contracts/INFERENCE_RULES.md` |
| Theme, components, chat/input specs | gospel `design/colors.md`, `design/identity.md`, `android/compose.md`, `android/glass.md`; local `contracts/UI_DESIGN_SPEC.md` |
| Tests | gospel `engineering/testing.md`, `android/testing.md`; local `contracts/UNIT_TESTING.md` |
| Telemetry / OTLP | `contracts/TELEMETRY_POLICY.md`; gospel `engineering/failures.md` |
| Desktop (Rust/Iced) | `contracts/DESKTOP_RULES.md`; gospel `rust.md`, `engineering/principles.md` |
| Any user-facing copy | gospel `design/voice.md` (local stub: `contracts/VOICE_RULES.md`) |

**Local exceptions to gospel canon** (rule / scope / reason / owner; the named
contract carries the detail). UI preserve-mode entries (legacy typography,
spacing, component metrics, motion, semantic colors on existing surfaces) are
recorded in the `UI_DESIGN_SPEC.md` §3 register, not restated here.

| Rule | Scope | Reason | Owner |
|---|---|---|---|
| Gospel component metrics (`android/compose.md`) | Chat, input bar, History (`UI_DESIGN_SPEC.md` §4 locked specs) | Locked product specs; change only via explicit migration sub-issue | Sean |
| No `NavController` in composables (`android/presentation.md`) | Graph-builder registration in `:app` / feature `navigation` packages | `NavGraphBuilder` registration requires the controller; screens and ViewModels never receive it | `ARCHITECTURE_RULES.md` |
| Indigo identity and glass chrome (`design/identity.md`, `android/glass.md`) | `desktop/` only | Desktop ships Neo-brutalist product chrome (peach accent, hard shadows, no glass) | Sean (`DESKTOP_RULES.md`) |
| Never pure black / white (`design/colors.md`) | Fullscreen media surfaces | `mediaStage` true black + `onMedia` white render media correctly in both modes | `UI_DESIGN_SPEC.md` §2 |
| Combine multiple sources in one application read model, never in the ViewModel; UI-replacement test for delegates (`android/presentation.md`) | `CacSessionDockController` three-source fetch and derivation, feature/chat delegates | ENC-1445 Option A per ticket; ENC-1425 gate 3, ENC-1426 gate 3, ENC-1428 gate 3 keep this derivation in chat UI state | Sean |

Changing facts — versions, module lists, model rosters, thresholds, schemas,
CI composition — live in build files, exported schemas, runtime registrations,
and `.github/`. Contracts point at them; they do not copy them. Unfamiliar APIs:
verify against authoritative docs or resolved dependencies.

## 2. Repository map

- `app/` shell (DI, navigation host, entrypoints); `core/domain/` models+rules;
  `core/application/` use cases + `*Port` interfaces.
- `core/infrastructure/data|inference|agent|toolsearch`
  implement ports (Room/sync/WorkManager; inference engines; UniFFI bridges;
  the tool-search resolver core, bound directly as its port and
  delegated to by the testing fake).
- `core/presentation/ui/` shared Compose/theme; `core/support/testing/` fakes;
  `core/support/notifications/` shared notification helpers.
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
- **Production diagnostics via Telemetry.** Record outcomes through
  `Telemetry`/`CrashBoundary` (`contracts/TELEMETRY_POLICY.md`). `DebugLog`
  (`:core:support:debuglog`) is local Logcat only; never use it as a
  substitute for a recorded outcome.
- **No Google Play, ever.** Personal/portfolio sideload only: no Play lanes,
  signing-for-distribution, or Test Lab store automation in CI or docs.

## 4. Plane and landing

Work items live in Plane project `ENC` (Plane MCP server or the Plane API),
not GitHub issues.
Ticket first: create if missing (`type::feature|bug|chore|polish`), set
**In Progress** when starting. One parent per feature; each chunk is a
sub-issue — never batch chunks into one change. Branch name comes from the
ticket. PR descriptions carry `Fixes [ENC-X]` — the bracketed reference
drives Plane's GitHub state automation (moves to In Review on open, Merged
on merge — a merge is not a deploy; functions auto-deploy, see
`contracts/WORKFLOW.md` §4); a plain `ENC-X` mention links without
moving state. `Deployed/Released` are manual and
parent-only; the one ENC-1147 exception lives in
`contracts/WORKFLOW.md` §4. Landing mechanics and the
status lifecycle: `contracts/WORKFLOW.md` only — don't restate them
elsewhere.

PR titles (CI-enforced, squash subject): `type(scope): imperative subject (KEY-123)`,
lowercase, no trailing period. Types mirror Plane type labels (`feature→feat`, `bug→fix`).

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