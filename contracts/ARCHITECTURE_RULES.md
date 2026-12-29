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
                                     (+ core:infrastructure:logging and
                                     core:support:notifications where declared) — nothing else
:core:application                 -> core:domain, core:telemetry-gate
                                     (api re-export: TelemetryEventPort and
                                     EmitOperationOutcomeUseCase moved there
                                     in ENC-1173 slice 1, packages unchanged)
:core:telemetry-gate              -> core:domain
:core:crash-boundary              -> core:domain
:core:support:debuglog            -> core:domain
:core:infrastructure:data         -> core:application, core:domain,
                                     core:infrastructure:docgen, core:infrastructure:logging,
                                     core:support:notifications, core:infrastructure:toolsearch
:core:infrastructure:inference    -> core:application, core:domain, core:infrastructure:logging,
                                     llama-android, local-image-gen-android
:core:infrastructure:agent        -> core:application, core:domain, core:infrastructure:logging
:core:infrastructure:docgen       -> core:application, core:domain
:core:infrastructure:logging      -> (pure JVM, javax.inject only)
:core:presentation:ui             -> core:application, core:domain, core:infrastructure:logging
:core:support:testing             -> core:domain, core:application, core:presentation:ui,
                                     core:infrastructure:logging, core:infrastructure:toolsearch,
                                     core:crash-boundary
:core:support:notifications       -> Android platform notification helpers only
                                     (no layer dependencies)
:core:infrastructure:toolsearch   -> core:domain, core:application (leaf
                                     infrastructure module: ToolSearchResolverCore,
                                     the production ToolSearchResolverPort
                                     implementation the testing fake delegates to)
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
- `:core:crash-boundary` — `BoundarySite`, `UnexpectedFailure` (rejects
  `EXPECTED` reasons at construction), and `CrashBoundary` (ENC-1283). Depends
  only on `:core:domain`. Isolated from `:core:domain` and
  `:core:infrastructure:data` (enforced by `TelemetryConsolidationKonsistTest`).
- `:core:support:debuglog` — zero-DI `DebugLog` local Logcat sink (ENC-1283).
  Depends only on `:core:domain` for `TelemetryPiiScrubber`; scrubs tags,
  messages, and throwables and gates `d`/`i` on `BuildConfig.DEBUG`.
- `:core:application` — every use case, outbound `*Port` (except
  `TelemetryEventPort` and `EmitOperationOutcomeUseCase`, owned by
  `:core:telemetry-gate`), and the unified `Telemetry` facade
  (`application/telemetry/Telemetry.kt`, ENC-1283 — sanctioned non-`*Port`
  facade exception matching ENC-1285 / gospel `observability.md`, injectable
  directly alongside use cases once wired). Depends on `:core:domain` and
  `:core:telemetry-gate` (re-exported via `api`); no Android/storage/network
  types in APIs — the same ban applies to `:core:telemetry-gate`. It is
  likewise an Android library module (plugin applied in
  `core/application/build.gradle.kts`).
- `:core:telemetry-gate` — `TelemetryEventPort` + `EmitOperationOutcomeUseCase`
  + `OperationOutcomePass` (sealed to `EmitOperationOutcomeUseCase`,
  ENC-1173; only the use case constructs the pass) only (carved out of
  `:core:application`, ENC-1173 slice 1; packages unchanged). Depends
  on domain only; likewise an Android library module.
  `:core:application` re-exports it via `api`.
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
contract. Second sanctioned exception (rule: wire-format ownership above;
scope: `ToolResultSummarizer` in `:core:domain` only; reason: its detail
JSON is part of the stored transcript contract beside the domain result
parsers it reuses, and encoding it in infrastructure would split one
pure summarization function across layers; owner: Sean) — the matching
detekt allowlist entry names this exception. Third sanctioned exception
(rule: wire-format ownership above; scope: `ToolCallDetailParser` and its shared
`ToolJsonHelpers` in `:core:domain` only; reason: it parses the stored detail/result JSON the
transcript sheet renders, beside `ToolResultSummarizer` whose shapes it
reads, and encoding it in infrastructure would split one pure parse across
layers; owner: Sean) — the matching detekt allowlist entry names this
exception. Fourth sanctioned exception
(rule: wire-format ownership above; scope: `LivingDocumentContract` in
`:core:domain` only; reason: the living-document contract text is the one
host-owned guidance surface, and the infrastructure pointer surfaces plus
the application lifecycle write all reference its typed path and text so
they cannot drift — rendering it in infrastructure would split the path,
text, and edit-context shape across layers; owner: Sean) — the matching
shape is cross-checked against `CacOutboxManifestParser` by a data-layer
test. Fifth sanctioned exception
(rule: wire-format ownership above; scope: `CacStateSchema`,
`CacSavedStateMigrator`, and `LivingPublishGatePolicy` in `:core:domain`
only (`LivingHtmlStaticChecks.kt` beside them holds the gate failure
types only and makes no JSON calls); reason: the declared
living-document schema, saved-state migration, and publish-gate
validation are host-owned domain policy that the application gate
port, the CAC ingest path, and the data WebView adapter all consume;
moving the JSON decode/encode into infrastructure would split
extraction from validation across layers; owner: Sean) — the matching
detekt allowlist entries name this exception (ENC-1096).

Forbidden imports follow the graph: domain imports nothing outward;
application imports no infrastructure/presentation/feature/app or framework
types in APIs; data/inference import no Compose UI.

## Presentation contract

Single `StateFlow<UiState>` per ViewModel; one-shot events via
`Channel<Event>` + `LaunchedEffect` (never `SharedFlow`); domain →
presentation mapping only in ViewModels/mappers; ViewModels depend on use
cases only. Detekt `enclave` rules enforce this (`ForbiddenRepositoryInViewModel`,
`ForbiddenPortInViewModel`, `ForbiddenDomainTypeInComposable`,
`ForbiddenDomainTypeInUiState`, `ForbiddenUseCaseInFeatureMapper`,
`ForbiddenSharedGraphViewModel`, `ForbiddenMultiplePublicStateFlowsInViewModel`,
`ForbiddenEagerStateInInViewModel`, `ForbiddenManualFlowMirroringInViewModel`,
`ForbiddenCombinePyramidInViewModel`, `ForbiddenMutableUiState`,
`ForbiddenAndroidTypesInUiState`, `ForbiddenNonLifecycleCollectAsState`,
`ForbiddenSharedFlowForEvents`, `RequireStableKeysInLazyLists`) at `maxIssues: 0` — fix debt, don't
suppress it. `ForbiddenBlanketSuppression` also rejects `LargeClass`,
`TooManyFunctions`, and `LongParameterList` on a ViewModel outside its
shrinking allowlist. Cross-module presentation ownership, route binding, and
`NavController` boundaries are enforced over the full AST by Konsist
(`./gradlew :detekt-rules:architectureTest`).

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
No blocking work in composables; stable keys on `items` and `itemsIndexed`
inside `LazyColumn`, `LazyRow`, `LazyVerticalGrid`, `LazyHorizontalGrid`,
`LazyVerticalStaggeredGrid`, and `LazyHorizontalStaggeredGrid`.

## Verification

`./gradlew :core:domain:assembleDebug :core:application:assembleDebug`,
`./gradlew :app:assembleDebug` for app/graph changes, `./gradlew detekt`,
`./gradlew :detekt-rules:test :detekt-rules:architectureTest`, and
`verifyModuleGraph` when module edges change. Issue tracking: Plane (ENC project).