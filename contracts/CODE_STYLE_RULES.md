# CODE_STYLE_RULES.md

Scope: Kotlin/Compose idioms, naming, formatting.
Canon: `contracts/gospel/kotlin.md` (conventions, coroutines/Flow, KDoc),
`contracts/gospel/android/compose.md` (stability, modifiers, state hoisting),
`contracts/gospel/android/presentation.md` (presentation mechanics), and
`contracts/gospel/engineering/failures.md` (worker exceptions, failure
classification). This file keeps Enclave examples and enforcement only.

## Local rules

- Dynamic layout animation: `Modifier.animateBounds()` inside `LookaheadScope`;
  legacy `animateContentSize` is not for complex structural changes.
- Detekt `enclave` set (`:detekt-rules`, `config/detekt/detekt.yml`,
  `maxIssues: 0`) enforces the style/architecture rows that matter:
  use-case-only ViewModels, no domain types in composables/UiState, no raw
  Material or color literals in features, no `ForbiddenMockKInTests` /
  `ForbiddenVerifyInViewModelTests` violations, no domain logging. Never
  broaden a suppression to hide debt — file a sub-issue.
- `ForbiddenProductionRunBlockingAndRawScope` (ENC-780) sanction record:
  production `runBlocking` and raw `CoroutineScope(...)` are forbidden,
  except in the files sanctioned inside that rule itself (its
  allowlist is maintained in the rule, like `ForbiddenDirectAndroidLog`'s
  bootstrap adapters; no site `@Suppress` and no
  `ForbiddenBlanketSuppression` exemption). The sanctioned categories are
  synchronous bridges over suspend APIs (ExoPlayer `DataSource.open`,
  LiteRT native toolset callbacks, the committed prompt store) and
  lifecycle-owned scopes (Android Services and long-lived singletons
  whose scope is the lifecycle). Any new sanctioned file is added to
  the rule's list with its category, not by suppressing the rule.
- `ForbiddenThreadSleepAndGlobalScope` (ENC-900): production `src/main`
  must not call `Thread.sleep` or reference `GlobalScope`. Wait with
  suspending `delay` and launch in a caller-owned scope. Zero allowlist;
  no site `@Suppress` and no `ForbiddenBlanketSuppression` exemption.
  Test sources are out of scope.
- `ForbiddenMutableUiState` and `ForbiddenAndroidTypesInUiState` (ENC-901):
  presentation `*UiState` / `*State` / `*Ui` data classes stay immutable
  (`val`, read-only collections, including inferred `mutableListOf` /
  `hashMapOf` and the other mutable collection types). Presentation
  model files, and those state classes when they live in another
  feature or app file, must not reference `android.*`, `Context`,
  `Drawable`, `Uri`, or `Bitmap` (nullable and generic forms included).
  Zero allowlist; no site `@Suppress` and no
  `ForbiddenBlanketSuppression` exemption. Domain and infrastructure
  state are out of scope.
- `ForbiddenNonLifecycleCollectAsState` (ENC-899): `app`, `feature`, and
  `:core:presentation:ui` `src/main` call `collectAsStateWithLifecycle()`,
  not `collectAsState()`. Zero allowlist.
- `ForbiddenSharedFlowForEvents` (ENC-899): ViewModels do not use
  `SharedFlow`, `MutableSharedFlow`, or `asSharedFlow()`. One-shot events
  use `Channel(BUFFERED)` and `receiveAsFlow()`. `StateFlow` stays allowed.
  Zero allowlist.
- `RequireStableKeysInLazyLists` (ENC-902): `items` and `itemsIndexed`
  inside `LazyColumn`, `LazyRow`, `LazyVerticalGrid`, `LazyHorizontalGrid`,
  `LazyVerticalStaggeredGrid`, and `LazyHorizontalStaggeredGrid`, and inside
  `LazyListScope`, `LazyGridScope`, and `LazyStaggeredGridScope` receivers,
  pass an explicit `key` (named, or the positional key lambda). `key = null`
  does not count, including parenthesized and `as`-cast null. Zero allowlist.
- `ForbiddenJUnit4InTests` (ENC-903): no JUnit 4 imports
  (`org.junit.Test`/`Before`/`After`/`Rule`/`Assert`) in unit tests
  (`src/test/`) or instrumented tests (`src/androidTest/`, ENC-889);
  use JUnit 5 (`org.junit.jupiter.api`). The shrinking allowlist of the
  exact legacy files censused at introduction lives inside the rule
  (entries only shrink; empty since ENC-889); no site `@Suppress`.
- Tests: JUnit 5 + Turbine + fakes from `:core:support:testing`
  (`UNIT_TESTING.md`). MockK only at third-party SDK boundaries with
  `@Suppress` + one-line justification; never `verify` in ViewModel tests.
- Coverage mandate and exemptions: `AGENTS.md` §3.
- Formatting (ktlint) is advisory, not a CI gate — fix what it reports in
  touched code; the CI gate composition lives in `contracts/WORKFLOW.md`.

| Element | Convention | Example |
|---|---|---|
| Package | lowercase dot-separated | `com.browntowndev.enclave.presentation.screen.chat` |
| Class/object, composable | PascalCase | `ChatViewModel`, `MessageBubble()` |
| Function | camelCase, verb-first | `onSendMessage()` |
| Property / backing flow | camelCase / `_uiState` | `isThinking`, `_uiState` |
| Constant / resource id | `UPPER_SNAKE_CASE` / snake_case | `MAX_REFINEMENT_ROUNDS`, `R.string.mode_auto` |
| Application ports | `*Port` suffix | `ChatPort` |

## Notifications (API 36+)

Active progress uses `Notification.ProgressStyle`; older APIs keep
`setProgress`. Never ship `setProgress` alone on API 36+.

```kotlin
val builder = NotificationCompat.Builder(context, CHANNEL_ID)
if (Build.VERSION.SDK_INT >= 36) {
    builder.setStyle(Notification.ProgressStyle().setProgress(progress).setStyledByProgress(true))
} else builder.setProgress(100, progress, false)
```

## Verification

Narrowest affected assemble + test task while iterating (e.g.
`:core:infrastructure:inference:testDebugUnitTest --tests "*ChangedClass*"`),
broaden before merge-sized changes (`testDebugUnitTest`, `./gradlew detekt`).