package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedModelRoutingUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.provided.SaveProvidedModelRoutingUseCase
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedModelRoutingPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
class ProvidedModelConfigureViewModelTest {
    private val endpoint =
        OpenRouterModelEndpoint(
            providerName = "Anthropic",
            providerSlug = "anthropic",
            contextLength = 1_000_000,
            promptPriceUsdPerMillion = 3.0,
            completionPriceUsdPerMillion = 15.0,
            quantization = "fp8",
            isOperational = true,
            uptime1d = 99.9,
            latency30m = 420.0,
            throughput30m = 88.0,
            status = 0,
        )
    private val model =
        ProvidedRosterModel(
            modelId = "anthropic/claude-sonnet-4.5",
            displayName = "Anthropic: Claude Sonnet 4.5",
            isMultimodal = true,
            contextLength = 1_000_000,
            promptUsdPerMillion = 3.0,
            completionUsdPerMillion = 15.0,
            supportsReasoning = true,
            endpoints = listOf(endpoint),
            allProvidersDown = false,
        )

    private fun viewModel(
        routingPort: FakeProvidedModelRoutingPort = FakeProvidedModelRoutingPort(),
        livePort: FakeLiveProvidedCatalogPort =
            FakeLiveProvidedCatalogPort(
                initialCatalog = listOf(model),
                initialState = ProvidedCatalogLoadState.Loaded(listOf(model)),
            ),
        modelId: String = model.modelId,
        errorHandler: FakeViewModelErrorHandler = FakeViewModelErrorHandler(),
    ): ProvidedModelConfigureViewModel {
        val rosterUseCase =
            ObserveProvidedRosterUseCase(FakeProvidedCatalogPort(), livePort)
        return ProvidedModelConfigureViewModel(
            savedStateHandle = SavedStateHandle(mapOf("modelId" to modelId)),
            observeProvidedRoster = rosterUseCase,
            observeProvidedModelRouting = ObserveProvidedModelRoutingUseCase(routingPort),
            saveProvidedModelRouting = SaveProvidedModelRoutingUseCase(routingPort),
            errorHandler = errorHandler,
        )
    }

    @Test
    fun `resolves model endpoints and defaults from catalog without refresh`() =
        runTest {
            val livePort =
                FakeLiveProvidedCatalogPort(
                    initialCatalog = listOf(model),
                    initialState = ProvidedCatalogLoadState.Loaded(listOf(model)),
                )
            val vm = viewModel(livePort = livePort)

            vm.uiState.test {
                val state = awaitItem()
                assertTrue(state.isFound)
                assertEquals("Anthropic: Claude Sonnet 4.5", state.displayName)
                assertEquals(1, state.endpoints.size)
                assertEquals(0, state.endpoints.single().status)
                assertEquals(OpenRouterRoutingConfiguration(), state.routing.toDomain())
                assertFalse(state.allProvidersDown)
                assertFalse(state.requiresDataCollection)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(0, livePort.refreshCalls)
        }

    @Test
    fun `flagged catalog model surfaces requiresDataCollection`() =
        runTest {
            val flagged = model.copy(requiresDataCollection = true)
            val livePort =
                FakeLiveProvidedCatalogPort(
                    initialCatalog = listOf(flagged),
                    initialState = ProvidedCatalogLoadState.Loaded(listOf(flagged)),
                )
            val vm = viewModel(livePort = livePort)

            vm.uiState.test {
                var state = awaitItem()
                while (!state.isFound) {
                    state = awaitItem()
                }
                assertTrue(state.requiresDataCollection)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `unknown model id reports not found`() =
        runTest {
            val vm = viewModel(modelId = "missing/model")

            vm.uiState.test {
                // Skip the initial value emitted before the first combine.
                var state = awaitItem()
                if (state.isFound) state = awaitItem()
                assertFalse(state.isFound)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `selecting a provider pins routing and save persists enforced config`() =
        runTest {
            val routingPort = FakeProvidedModelRoutingPort()
            val vm = viewModel(routingPort = routingPort)

            vm.uiState.test {
                var state = awaitItem()
                while (!state.isFound) {
                    state = awaitItem()
                }
                vm.onSelectPreferredProvider("anthropic")
                var pinned = awaitItem()
                while (pinned.routing.preferredProvider != "anthropic") {
                    pinned = awaitItem()
                }
                assertFalse(pinned.routing.allowFallbacks)

                vm.save()
                advanceUntilIdle()
                cancelAndIgnoreRemainingEvents()
            }

            val stored = routingPort.snapshot.value[model.modelId]
            assertEquals("anthropic", stored?.preferredProvider)
            assertFalse(stored?.allowFallbacks ?: true)
        }

    @Test
    fun `stored routing seeds the draft`() =
        runTest {
            val stored =
                OpenRouterRoutingConfiguration(
                    allowFallbacks = false,
                    requireParameters = true,
                    preferredProvider = "anthropic",
                )
            val routingPort = FakeProvidedModelRoutingPort(mapOf(model.modelId to stored))
            val vm = viewModel(routingPort = routingPort)

            vm.uiState.test {
                var state = awaitItem()
                while (state.routing.preferredProvider != "anthropic") {
                    state = awaitItem()
                }
                assertTrue(state.routing.requireParameters)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `pinning then clearing restores allowFallbacks`() =
        runTest {
            val vm = viewModel()

            vm.uiState.test {
                var state = awaitItem()
                while (!state.isFound) {
                    state = awaitItem()
                }
                vm.onSelectPreferredProvider("anthropic")
                var pinned = awaitItem()
                while (pinned.routing.preferredProvider != "anthropic") {
                    pinned = awaitItem()
                }
                assertFalse(pinned.routing.allowFallbacks)

                vm.onSelectPreferredProvider(null)
                var cleared = awaitItem()
                while (cleared.routing == pinned.routing) {
                    cleared = awaitItem()
                }
                assertEquals(null, cleared.routing.preferredProvider)
                assertTrue(cleared.routing.allowFallbacks)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `successful save invokes the success callback`() =
        runTest {
            val routingPort = FakeProvidedModelRoutingPort()
            val vm = viewModel(routingPort = routingPort)
            var succeeded = false

            vm.save(onSuccess = { succeeded = true })
            advanceUntilIdle()

            assertTrue(succeeded)
            assertEquals(OpenRouterRoutingConfiguration(), routingPort.snapshot.value[model.modelId])
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `failed save does not invoke the success callback`() =
        runTest {
            val routingPort = FakeProvidedModelRoutingPort()
            routingPort.failure = RuntimeException("save failed")
            val errorHandler = FakeViewModelErrorHandler()
            val vm = viewModel(routingPort = routingPort, errorHandler = errorHandler)
            var succeeded = false

            vm.save(onSuccess = { succeeded = true })
            advanceUntilIdle()

            assertFalse(succeeded)
            val request = errorHandler.handledRequests.single()
            assertEquals("settings.provided-model.save", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("provided_model_save_failed", request.devMessage)
        }

}
