package com.browntowndev.enclave.application.usecase.provided

import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogFailureReason
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ObserveProvidedRosterUseCaseTest {
    private fun model(modelId: String) =
        ProvidedRosterModel(
            modelId = modelId,
            displayName = modelId,
            isMultimodal = true,
            contextLength = 400000,
            promptUsdPerMillion = 1.25,
            completionUsdPerMillion = 10.0,
            supportsReasoning = true,
        )

    @Test
    fun `start launches exactly one refresh`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake, FakeLiveProvidedCatalogPort())

            useCase.start(TestScope(testScheduler))
            testScheduler.advanceUntilIdle()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `second start does not launch a second refresh`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake, FakeLiveProvidedCatalogPort())

            useCase.start(TestScope(testScheduler))
            useCase.start(TestScope(testScheduler))
            testScheduler.advanceUntilIdle()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `direct refresh runs exactly once`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake, FakeLiveProvidedCatalogPort())

            useCase.refresh()
            useCase.refresh()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `refresh before start still allows only the one fetch`() =
        runTest {
            val fake = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(fake, FakeLiveProvidedCatalogPort())

            useCase.refresh()
            useCase.start(TestScope(testScheduler))
            testScheduler.advanceUntilIdle()

            assertEquals(1, fake.refreshCalls)
        }

    @Test
    fun `current returns empty roster with Loading state when live catalog has not loaded`() {
        val fake =
            FakeProvidedCatalogPort(
                initialRoster = listOf(model("openai/gpt-5")),
                initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
            )
        val useCase = ObserveProvidedRosterUseCase(fake, FakeLiveProvidedCatalogPort())

        assertEquals(
            ProvidedRosterSnapshot(
                roster = emptyList(),
                defaultEnabledModelIds = setOf("openai/gpt-5"),
                catalogState = ProvidedCatalogLoadState.Loading,
            ),
            useCase.current(),
        )
    }

    @Test
    fun `live catalog replaces roster while defaults stay from Remote Config`() =
        runTest {
            val roster = FakeProvidedCatalogPort(
                initialRoster = listOf(model("openai/gpt-5")),
                initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
            )
            val liveModels = listOf(model("openai/gpt-5"), model("acme/new-model"))
            val live = FakeLiveProvidedCatalogPort(initialCatalog = liveModels)
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            useCase().test {
                val snapshot = awaitItem()
                assertEquals(listOf("openai/gpt-5", "acme/new-model"), snapshot.roster.map { it.modelId })
                assertEquals(setOf("openai/gpt-5"), snapshot.defaultEnabledModelIds)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(
                ProvidedRosterSnapshot(
                    roster = liveModels,
                    defaultEnabledModelIds = setOf("openai/gpt-5"),
                    catalogState = ProvidedCatalogLoadState.Loaded(liveModels),
                ),
                useCase.current(),
            )
        }

    @Test
    fun `preserves trendingModelIds from loaded live catalog state`() =
        runTest {
            val liveModels = listOf(model("openai/gpt-5"), model("acme/new-model"))
            val roster = FakeProvidedCatalogPort(initialRoster = emptyList())
            val live =
                FakeLiveProvidedCatalogPort(
                    initialState =
                        ProvidedCatalogLoadState.Loaded(
                            models = liveModels,
                            builtAtMillis = 42L,
                            trendingModelIds = listOf("acme/new-model", "openai/gpt-5"),
                        ),
                )
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            val loaded = useCase.current().catalogState as ProvidedCatalogLoadState.Loaded
            assertEquals(listOf("acme/new-model", "openai/gpt-5"), loaded.trendingModelIds)
        }

    @Test
    fun `failed live catalog returns Failed state and zero roster models`() =
        runTest {
            val roster = FakeProvidedCatalogPort(
                initialRoster = listOf(model("openai/gpt-5")),
                initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
            )
            val failedState = ProvidedCatalogLoadState.Failed(ProvidedCatalogFailureReason.HTTP_ERROR, httpStatus = 502)
            val live = FakeLiveProvidedCatalogPort(initialState = failedState)
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            useCase().test {
                val snapshot = awaitItem()
                assertTrue(snapshot.roster.isEmpty())
                assertEquals(failedState, snapshot.catalogState)
                assertEquals(setOf("openai/gpt-5"), snapshot.defaultEnabledModelIds)
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(useCase.current().roster.isEmpty())
            assertEquals(failedState, useCase.current().catalogState)
        }

    @Test
    fun `signed out live catalog returns SignedOut state and zero roster models`() =
        runTest {
            val roster = FakeProvidedCatalogPort(
                initialRoster = listOf(model("openai/gpt-5")),
                initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
            )
            val live = FakeLiveProvidedCatalogPort(initialState = ProvidedCatalogLoadState.SignedOut)
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            assertTrue(useCase.current().roster.isEmpty())
            assertEquals(ProvidedCatalogLoadState.SignedOut, useCase.current().catalogState)
        }

    @Test
    fun `collecting the flow triggers a live refresh without blocking first emission`() =
        runTest {
            val roster = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val live = FakeLiveProvidedCatalogPort()
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            useCase().test {
                val first = awaitItem()
                assertTrue(first.roster.isEmpty())
                assertEquals(ProvidedCatalogLoadState.Loading, first.catalogState)
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(live.refreshCalls >= 1)
        }

    @Test
    fun `refresh refreshes live every call but Remote Config only once`() =
        runTest {
            val roster = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val live = FakeLiveProvidedCatalogPort()
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            useCase.refresh()
            useCase.refresh()

            assertEquals(1, roster.refreshCalls)
            assertEquals(2, live.refreshCalls)
        }

    @Test
    fun `live row inherits supportsReasoning from Remote Config row`() =
        runTest {
            val roster =
                FakeProvidedCatalogPort(
                    initialRoster = listOf(model("openai/gpt-5")),
                    initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
                )
            val liveRow = model("openai/gpt-5").copy(displayName = "Live GPT-5", supportsReasoning = false)
            val live = FakeLiveProvidedCatalogPort(initialCatalog = listOf(liveRow))
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            val merged = useCase.current()

            assertEquals(listOf(liveRow.copy(supportsReasoning = true)), merged.roster)
            assertTrue(merged.roster.single().supportsReasoning)
        }

    @Test
    fun `RC only model absent from non-empty live catalog disappears`() =
        runTest {
            val roster =
                FakeProvidedCatalogPort(
                    initialRoster = listOf(model("openai/gpt-5"), model("anthropic/claude-sonnet-4.5")),
                    initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
                )
            val live =
                FakeLiveProvidedCatalogPort(initialCatalog = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            useCase().test {
                val snapshot = awaitItem()
                assertEquals(listOf("openai/gpt-5"), snapshot.roster.map { it.modelId })
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(listOf("openai/gpt-5"), useCase.current().roster.map { it.modelId })
        }

    @Test
    fun `clearing live catalog transitions snapshot to SignedOut with zero models`() =
        runTest {
            val roster =
                FakeProvidedCatalogPort(
                    initialRoster = listOf(model("openai/gpt-5")),
                    initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
                )
            val live =
                FakeLiveProvidedCatalogPort(initialCatalog = listOf(model("acme/new-model")))
            val useCase = ObserveProvidedRosterUseCase(roster, live)
            assertEquals(listOf("acme/new-model"), useCase.current().roster.map { it.modelId })

            live.clear()

            assertTrue(useCase.current().roster.isEmpty())
            assertEquals(ProvidedCatalogLoadState.SignedOut, useCase.current().catalogState)
        }

    @Test
    fun `live catalog landing after collection starts transitions from Loading to Loaded`() =
        runTest {
            val roster =
                FakeProvidedCatalogPort(
                    initialRoster = listOf(model("openai/gpt-5")),
                    initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
                )
            val live = FakeLiveProvidedCatalogPort()
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            useCase().test {
                val first = awaitItem()
                assertTrue(first.roster.isEmpty())
                assertEquals(ProvidedCatalogLoadState.Loading, first.catalogState)

                live.updateCatalog(listOf(model("acme/new-model")), builtAtMillis = 1234L)

                val second = awaitItem()
                assertEquals(listOf("acme/new-model"), second.roster.map { it.modelId })
                assertEquals(1234L, (second.catalogState as ProvidedCatalogLoadState.Loaded).builtAtMillis)
                assertEquals(setOf("openai/gpt-5"), second.defaultEnabledModelIds)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `failed Remote Config refresh resets the claim and still runs the live refresh`() =
        runTest {
            val roster = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val live = FakeLiveProvidedCatalogPort()
            val useCase = ObserveProvidedRosterUseCase(roster, live)
            roster.nextRefreshFailure = IOException("rc unavailable")

            // First call: RC fails, the claim resets, and the live
            // refresh still runs for this call (no throw).
            useCase.refresh()
            assertEquals(1, roster.refreshCalls)
            assertEquals(1, live.refreshCalls)

            // Second call retries the RC fetch because the claim reset.
            useCase.refresh()
            assertEquals(2, roster.refreshCalls)
            assertEquals(2, live.refreshCalls)
        }

    @Test
    fun `non-exception Throwable from Remote Config resets claim and still runs live refresh`() =
        runTest {
            val roster = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val live = FakeLiveProvidedCatalogPort()
            val useCase = ObserveProvidedRosterUseCase(roster, live)
            roster.nextRefreshFailure = AssertionError("rc exploded")

            // First call: RC throws a non-Exception Throwable, the
            // claim resets, and the live refresh still runs (no throw).
            useCase.refresh()
            assertEquals(1, roster.refreshCalls)
            assertEquals(1, live.refreshCalls)

            // Second call retries the RC fetch because the claim reset.
            useCase.refresh()
            assertEquals(2, roster.refreshCalls)
            assertEquals(2, live.refreshCalls)
        }

    @Test
    fun `live reasoning flag survives the merge when Remote Config row lacks it`() =
        runTest {
            val rosterModel = model("openai/gpt-5").copy(supportsReasoning = false)
            val roster =
                FakeProvidedCatalogPort(
                    initialRoster = listOf(rosterModel),
                    initialDefaultEnabledModelIds = setOf("openai/gpt-5"),
                )
            val liveRow = model("openai/gpt-5").copy(displayName = "Live GPT-5", supportsReasoning = true)
            val live = FakeLiveProvidedCatalogPort(initialCatalog = listOf(liveRow))
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            val merged = useCase.current()

            assertEquals(listOf(liveRow), merged.roster)
            assertTrue(merged.roster.single().supportsReasoning)
        }

    @Test
    fun `cancelled Remote Config refresh releases the claim for a later retry`() =
        runTest {
            val roster = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val live = FakeLiveProvidedCatalogPort()
            val useCase = ObserveProvidedRosterUseCase(roster, live)
            roster.nextRefreshFailure = CancellationException("cancelled")

            var cancelled = false
            try {
                async { useCase.refresh() }.await()
            } catch (_: CancellationException) {
                cancelled = true
            }

            assertTrue(cancelled)
            useCase.refresh()

            assertEquals(2, roster.refreshCalls)
            assertEquals(1, live.refreshCalls)
        }

    @Test
    fun `refresh returns the live fetch outcome`() =
        runTest {
            val roster = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val live = FakeLiveProvidedCatalogPort(initialCatalog = listOf(model("openai/gpt-5")))
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            assertTrue(useCase.refresh(forceRefresh = true))

            live.nextRefreshSucceeds = false
            assertEquals(false, useCase.refresh(forceRefresh = true))
            // A failed forced refresh keeps the Loaded catalog visible.
            assertEquals(
                ProvidedCatalogLoadState.Loaded(listOf(model("openai/gpt-5"))),
                useCase.current().catalogState,
            )

            // The failure knob is consumed once; the next refresh succeeds.
            assertTrue(useCase.refresh(forceRefresh = true))
        }

    @Test
    fun `live refresh throwing a non-exception error never substitutes Remote Config roster`() =
        runTest {
            val roster = FakeProvidedCatalogPort(initialRoster = listOf(model("openai/gpt-5")))
            val live = FakeLiveProvidedCatalogPort()
            live.nextRefreshFailure = AssertionError("live exploded")
            val useCase = ObserveProvidedRosterUseCase(roster, live)

            useCase().test {
                val snapshot = awaitItem()
                assertTrue(snapshot.roster.isEmpty())
                advanceUntilIdle()
                cancelAndIgnoreRemainingEvents()
            }
            assertTrue(live.refreshCalls >= 1)
        }
}
