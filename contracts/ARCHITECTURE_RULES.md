# ARCHITECTURE_RULES.md

Scope: Android module graph, layer responsibilities, presentation state,
navigation/Scaffold, IME, platform anchors.
Canon: `contracts/gospel/engineering/principles.md` (boundaries, ownership)
and `contracts/gospel/android/architecture.md` (layers, ports, entrypoints);
presentation, navigation/Scaffold, and accessibility/previews in
`contracts/gospel/android/presentation.md`. This file keeps only Enclave's
graph and local decisions. Telemetry also enforces `TELEMETRY_POLICY.md`.

## Module graph (main edges, exact; `settings.gradle.kts` + module build files are the source; test-only edges omitted)

```text
:app                              -> core:domain, core:application, core:infrastructure:*,
                                     core:presentation:ui, feature:*
:feature:*                        -> core:domain, core:application, core:presentation:ui
                                     (+ core:infrastructure:logging where declared) — nothing else
:core:application                 -> core:domain
:core:infrastructure:data         -> core:application, core:domain,
                                     core:infrastructure:docgen, core:infrastructure:logging
:core:infrastructure:inference    -> core:application, core:domain, core:infrastructure:logging,
                                     llama-android, local-image-gen-android
:core:infrastructure:agent        -> core:application, core:domain, core:infrastructure:logging
:core:infrastructure:docgen       -> core:application, core:domain
:core:infrastructure:logging      -> (pure JVM, javax.inject only)
:core:presentation:ui             -> core:application, core:domain, core:infrastructure:logging
:core:support:testing             -> core:domain, core:application, core:presentation:ui,
                                     core:infrastructure:logging
:llama-android / :local-image-gen-android -> native wrappers (standalone); their only
                                     consumer above is :core:infrastructure:inference
:whisper-android                  -> composite included build (see settings.gradle.kts);
                                     :app depends on it directly, not via
                                     :core:infrastructure:inference (see app/build.gradle.kts)
:core:domain                      -> nothing app/feature/infrastructure/application/UI/native
:detekt-rules                     -> Detekt API only; not a runtime dependency
```

Features never import infrastructure implementations or native bridges — `:app`
DI wires them behind application ports/use cases. `:core:infrastructure:inference`
is the only module depending on `:llama-android`/`:local-image-gen-android`.
Root `./gradlew verifyModuleGraph` (run in CI's detekt job) fails on legacy
`:core:data`/`:feature:inference` edges or any feature→infrastructure/native edge.

## Layer responsibilities

- `:core:domain` — models, rules/policies/services, test fixtures. No use cases
  or ports here; no Android/Compose/Hilt/Room/native types in public APIs. It
  is an Android library module, not a pure JVM module (plugin applied in
  `core/domain/build.gradle.kts`).
- `:core:application` — every use case and outbound `*Port`. Depends on domain
  only; no Android/storage/network types in APIs. It is likewise an Android
  library module (plugin applied in `core/application/build.gradle.kts`).
- `:core:infrastructure:*` — port implementations (class names may keep
  `*Repository`), persistence, network, WorkManager, entity↔domain mapping.
  No Compose UI (`logging` is cross-cutting infrastructure, not a layer).
- `:core:presentation:ui`, `:feature:*` — Compose + presentation logic;
  ViewModels map domain → presentation models.
- `:app` — shell, DI composition, navigation wiring, entrypoints.

Wire formats are owned by adapters: `:core:domain` and `:core:application`
return plain typed values (sealed outcomes, models); JSON/DTO encoding
happens only in `:core:infrastructure:*` mappers/adapters. Detekt
`ForbiddenJsonEncodingInApplication` bans `buildJsonObject`/`buildJsonArray`
in `:core:application` main at `maxIssues: 0` — return a typed outcome and
encode it in infrastructure instead. Sanctioned exception: tool-parameter
JSON encoding in domain (`ToolParameters` and related tool-definition
types) is the domain-held contract with `agent_core` and stays in
`:core:domain`; do not add silent code-level exemptions beyond this
contract.

Forbidden imports follow the graph: domain imports nothing outward;
application imports no infrastructure/presentation/feature/app or framework
types in APIs; data/inference import no Compose UI.

## Presentation contract

One-shot events via `Channel<Event>` + `LaunchedEffect` (never `SharedFlow`);
domain → presentation mapping only in ViewModels/mappers; ViewModels depend
on use cases only. Detekt `enclave` rules enforce this
(`ForbiddenRepositoryInViewModel`, `ForbiddenPortInViewModel`,
`ForbiddenDomainTypeInComposable`, `ForbiddenDomainTypeInUiState`,
`ForbiddenUseCaseInFeatureMapper`) at `maxIssues: 0` — fix debt, don't
suppress it.

### Independent state (replaces the single-StateFlow count rule, ENC-880)

A *state* is a discrete independent unit that a distinct UI part renders
from. A ViewModel exposes **multiple** public `StateFlow`s when slices are
independent; the number of states is not the rule — independence is. Keep
exactly one primary state for home/core content that must render from a
consistent snapshot.

Split a slice into its own public state when **any** holds (the PR that
splits names which clauses):

1. different change rate (e.g. per-keystroke drafts vs. repository-backed
   lists);
2. different consumer sub-tree/section/sheet/destination;
3. different lifecycle/loading/failure (own period input, own in-flight
   test, own error surface);
4. no atomic-consistency need with the primary snapshot.

A slice stays in the primary state when the UI needs it consistent with the
primary content in the same snapshot (clause 4 fails).

Flow-management rules:

- State types are immutable data classes updated with `copy()`; no mutable,
  Android, or domain types in state (existing mapping/`ForbiddenDomainTypeInUiState`
  rules unchanged).
- **No field lives in two states.** A fact owned by a split state is removed
  (or defaulted and never populated) in the primary state.
- Every public state is `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)`.
  No manual collect-and-update into UI state via `viewModelScope.launch`;
  an exception (e.g. `Eagerly` for a state that must be warm before first
  frame) is named and justified in code at the declaration.
- Upstreams are `distinctUntilChanged()` (or `distinctUntilChangedBy` with a
  named fingerprint) **before** `combine`.
- Expensive intermediates are shared once (`stateIn`/`shareIn(replay = 1)`);
  never collect the same upstream separately per downstream state. The final
  stitch into each public state is cheap `copy()` only — heavy mapping stays
  upstream behind the shared flow (positive example: Download's
  `activeOptionalPackPromptFlow` with its own `stateIn`, final `combine`
  only copies).
- Multi-source composition over repositories stays in an application-layer
  use case/interactor returning one domain read model (unchanged); the
  presentation layer only maps that read model.

### Delegate/coordinator sorting

Test: *would this logic still exist if the screen were replaced by a
different UI?*

- **Yes → application logic.** Move it to the application layer as a use
  case/interactor: combining repositories, durable/session facts, business
  rules (e.g. vault-reconciliation sequencing, last-model deletion guard).
- **No → presentation logic.** Stays as a feature coordinator/delegate:
  drafts, sheet visibility, wizard steps.

Enforcement note: Detekt dependency rules (`ForbiddenRepositoryInViewModel`,
`ForbiddenPortInViewModel`) apply to coordinators/delegates a ViewModel
injects, not only to `*ViewModel` classes (path-wide enforcement in
`/feature/` and `/app/`).

## Navigation and Scaffold

`:app` owns the `NavHost` and creates the controller (`EnclaveApp` /
`presentation/navigation/`). Sanctioned exception: graph-builder extensions
(in `:app` navigation or a feature's `navigation` package, e.g. settings) may
receive the controller only to register destinations and immediately derive
navigate/pop/back-stack-entry callbacks. Screens and ViewModels never receive
it — they get lambdas/state. Each screen owns its `Scaffold`+top bar; never
thread root `paddingValues` down the tree.

Canonical chat IME pattern:

```kotlin
Scaffold(contentWindowInsets = WindowInsets(0)) { innerPadding ->
    Column(Modifier.fillMaxSize().padding(innerPadding)
        .navigationBarsPadding().imePadding()) {
        Box(Modifier.weight(1f)) { MessageList(...) }
        InputBar(...)
    }
}
```

Manifest `android:windowSoftInputMode="adjustResize"`; `enableEdgeToEdge()` in
`MainActivity.onCreate()`. No layout thrash on keyboard toggle; typing must
not recompose the message list.

## Platform anchors

Target Android 14+ (minSdk 34 in build files; Material 3 only). `dataSync`
foreground services are cumulative-timeout limited — background work must be
resumable (byte-offset resumption for IO; `Result.retry()` where quota applies).
Progress reaches UI only via `WorkManager.setProgress`/`WorkInfo` — no
singleton callbacks. Unique work uses `KEEP`/`REPLACE`. Notifications for
active journeys use `Notification.ProgressStyle` (see `CODE_STYLE_RULES.md`).
No blocking work in composables; stable keys on all lazy-list items.

## Verification

`./gradlew :core:domain:assembleDebug :core:application:assembleDebug`,
`./gradlew :app:assembleDebug` for app/graph changes, `./gradlew detekt`, and
`verifyModuleGraph` when module edges change. Issue tracking: Linear (ENC team).