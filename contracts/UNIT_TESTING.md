# UNIT_TESTING.md

Scope: Android unit tests and instrumented tests (`src/androidTest/`).
Canon: `contracts/gospel/engineering/testing.md`
(evidence levels, doubles, assertions) and
`contracts/gospel/android/testing.md` (JUnit/Turbine stack, fakes, patterns).
This file keeps Enclave's stack, fakes, worked references, and gates.

## Rules

| Always | Never |
|---|---|
| JUnit 5 (`org.junit.jupiter.api`); Turbine for Flow/StateFlow assertions | JUnit 4 in new tests (`@Rule`, `@Test(expected=…)`) |
| Hand-written fakes from `:core:support:testing` for Enclave-owned ports | `mockk` an owned `*Port`, or mock Android classes (`Context`, `Bundle`) — use Robolectric/fakes |
| State-based assertions (assert resulting state, not call counts) | `verify`/`coVerify` in ViewModel tests |
| `MainDispatcherRule` (`@ExtendWith`) + `StandardTestDispatcher` under `runTest` | `delay(N)` polls to await real `Dispatchers.IO` work (see below) |

A new outbound port ships its fake in `:core:support:testing` in the same
change (`Fake<Port>` with seed/fail toggles; `MainDispatcherRule`, fixtures
live there too). Feature-local fakes only when single-use. MockK is allowed
only at third-party SDK boundaries, with `@Suppress("ForbiddenMockKInTests")`
+ one-line justification — Detekt enforces both rows above.

Awaiting fire-and-forget persistence: inside `runTest`, `delay()` advances
virtual time and cannot wait for `scope.launch(Dispatchers.IO)`. Either
inject a `TestDispatcher` for the IO path and `advanceUntilIdle()`
(preferred; precedent: `DownloadWorkRepositoryChainTest`), or `join()` the
background jobs — then assert both cache and DB state.

Minimal local shape (full patterns: `contracts/gospel/android/testing.md`):

```kotlin
@ExtendWith(MainDispatcherRule::class)
class ChatViewModelTest {
    private val fakeChatPort = FakeChatPort()
    private val viewModel = ChatViewModel(ObserveMessagesUseCase(fakeChatPort))

    @Test fun send_updatesList() = runTest {
        viewModel.uiState.test {
            assertEquals(ChatUiState.Empty, awaitItem())
            viewModel.sendMessage("Hello")
            assertTrue(awaitItem() is ChatUiState.Loading)
            assertEquals("Hello", (awaitItem() as ChatUiState.Success).messages.last().text)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
```

## References

Golden examples are **not tracked** in this repo. `./golden-test-examples-download.sh`
fetches upstream Now-in-Android examples into `golden-test-examples/` locally
for pattern reference only. Prefer tracked precedents: the fakes in
`:core:support:testing`, feature ViewModel tests (e.g.
`feature/settings/src/test/kotlin/com/browntowndev/enclave/feature/settings/SettingsViewModelTest.kt`), and data tests such as
`DownloadWorkRepositoryChainTest` / `EnclaveDatabaseMigrationTest`.

## Screenshot and coverage gates

- Shared `:core:presentation:ui` components carry `@Preview` for
  **Tonal + Neo × Light + Dark** with screenshot goldens
  (`testDebugScreenshotTestDefaultTestSuite`). Re-record only via the
  documented `screenshot-record` flow and review every regenerated PNG.
  Screenshot tests run nightly (contracts/WORKFLOW.md section 2);
  there is no CI device-test lane (cut in ENC-568); the androidTest harnesses (e.g. the ChatTitleGenerator harness and MainScreenErrorTest) are manual-only, run by hand per their KDoc.
- Coverage is opt-in: plain runs attach no JaCoCo agent; use `-Pcoverage` or
  a `jacoco*Report` task. CI does not request coverage reports.
- Firestore sync test coverage stays as-is; don't replace Enclave sync patterns with upstream examples.
- `./gradlew detekt` must pass at `maxIssues: 0`, including
  `ForbiddenMockKInTests`, `ForbiddenVerifyInViewModelTests`, and
  `ForbiddenJUnit4InTests` (ENC-903; extended to `src/androidTest/` and
  its in-rule allowlist emptied by ENC-889 — every censused legacy file,
  including `UnlockVaultScreenTest` and both `:app` instrumented tests,
  has migrated to JUnit 5). Landing
  composition: `contracts/WORKFLOW.md`.