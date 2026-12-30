package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.SetProvidedMediaModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ProvidedMediaEnabledModelsUseCasesTest {
    private val fluxSchnell =
        DiscoveredApiModel(
            id = "fal-ai/flux/schnell",
            name = "Flux Schnell",
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
        )
    private val fluxDev =
        DiscoveredApiModel(
            id = "fal-ai/flux/dev",
            name = "Flux Dev",
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
        )

    @Test
    fun `catalog refresh fetches Fal with blank credential and loads models`() =
        runTest {
            val catalog = FakeApiModelCatalogPort()
            catalog.modelsResult = ApiModelCatalogResult(models = listOf(fluxSchnell, fluxDev))
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog, FalCatalogRateLimitBackoff(TestClock()))

            assertEquals(ProvidedMediaCatalogLoadState.Loading, useCase.loadState.value)
            assertTrue(useCase.refresh())

            assertEquals(
                ProvidedMediaCatalogLoadState.Loaded(models = listOf(fluxSchnell, fluxDev)),
                useCase.loadState.value,
            )
            assertEquals(
                listOf(FakeApiModelCatalogPort.FetchModelsCall(ApiProvider.FAL, "", null)),
                catalog.fetchModelsCalls,
            )
            assertEquals(setOf("fal-ai/flux/schnell", "fal-ai/flux/dev"), useCase.currentModelIds())
        }

    @Test
    fun `catalog refresh failure sets Failed and retry re-invokes fetch`() =
        runTest {
            val catalog = FakeApiModelCatalogPort()
            catalog.fetchModelsFailure =
                ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.NETWORK_ERROR,
                    message = "offline",
                )
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog, FalCatalogRateLimitBackoff(TestClock()))

            assertFalse(useCase.refresh())
            assertEquals(ProvidedMediaCatalogLoadState.Failed, useCase.loadState.value)
            assertTrue(useCase.currentModelIds().isEmpty())

            catalog.fetchModelsFailure = null
            catalog.modelsResult = ApiModelCatalogResult(models = listOf(fluxSchnell))
            assertTrue(useCase.refresh())

            assertEquals(
                ProvidedMediaCatalogLoadState.Loaded(models = listOf(fluxSchnell)),
                useCase.loadState.value,
            )
            assertEquals(2, catalog.fetchModelsCalls.size)
        }

    @Test
    fun `refreshIfNotLoaded keeps a loaded catalog without refetching`() =
        runTest {
            val catalog = FakeApiModelCatalogPort()
            catalog.modelsResult = ApiModelCatalogResult(models = listOf(fluxSchnell))
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog, FalCatalogRateLimitBackoff(TestClock()))
            assertTrue(useCase.refresh())

            catalog.fetchModelsFailure =
                ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.NETWORK_ERROR,
                    message = "offline",
                )
            assertTrue(useCase.refreshIfNotLoaded())

            assertEquals(
                ProvidedMediaCatalogLoadState.Loaded(models = listOf(fluxSchnell)),
                useCase.loadState.value,
            )
            assertEquals(1, catalog.fetchModelsCalls.size)
        }

    @Test
    fun `refreshIfNotLoaded fetches while the catalog is not loaded`() =
        runTest {
            val catalog = FakeApiModelCatalogPort()
            catalog.modelsResult = ApiModelCatalogResult(models = listOf(fluxSchnell))
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog, FalCatalogRateLimitBackoff(TestClock()))

            assertTrue(useCase.refreshIfNotLoaded())

            assertEquals(
                ProvidedMediaCatalogLoadState.Loaded(models = listOf(fluxSchnell)),
                useCase.loadState.value,
            )
            assertEquals(1, catalog.fetchModelsCalls.size)
        }

    @Test
    fun `refreshIfNotLoaded during an in-flight fetch reuses it instead of refetching`() =
        runTest {
            val fetchStarted = CompletableDeferred<Unit>()
            val releaseFetch = CompletableDeferred<Unit>()
            var fetchCount = 0
            val gatedCatalog =
                FakeApiModelCatalogPort().apply {
                    falPageHandler = {
                        fetchCount++
                        fetchStarted.complete(Unit)
                        releaseFetch.await()
                        ApiModelCatalogResult(models = listOf(fluxSchnell))
                    }
                }
            val useCase = ObserveProvidedMediaCatalogUseCase(gatedCatalog, FalCatalogRateLimitBackoff(TestClock()))

            val first = async { useCase.refresh() }
            fetchStarted.await()
            val second = async { useCase.refreshIfNotLoaded() }
            releaseFetch.complete(Unit)

            assertTrue(first.await())
            assertTrue(second.await())
            assertEquals(1, fetchCount)
            assertEquals(
                ProvidedMediaCatalogLoadState.Loaded(models = listOf(fluxSchnell)),
                useCase.loadState.value,
            )
        }

    @Test
    fun `disable while unseeded seeds from baseline and invalid id is rejected`() =
        runTest {
            val port = FakeProvidedMediaEnabledModelsPort()
            val setEnabled = SetProvidedMediaModelEnabledUseCase(port)

            assertEquals(
                SetProvidedMediaModelEnabledOutcome.InvalidModelId,
                setEnabled(modelId = " ", enabled = false),
            )
            assertEquals(
                SetProvidedMediaModelEnabledOutcome.Updated,
                setEnabled(
                    modelId = "fal-ai/flux/schnell",
                    enabled = false,
                    baselineModelIds = setOf("fal-ai/flux/schnell", "fal-ai/flux/dev"),
                ),
            )

            val state = port.getState()
            assertTrue(state.isSeeded)
            assertEquals(setOf("fal-ai/flux/dev"), state.enabledModelIds)
        }

    @Test
    fun `observe delegates to port state`() =
        runTest {
            val port = FakeProvidedMediaEnabledModelsPort()
            val observe = ObserveProvidedMediaEnabledModelsUseCase(port)

            SetProvidedMediaModelEnabledUseCase(port)(
                modelId = "fal-ai/flux/dev",
                enabled = true,
                baselineModelIds = setOf("fal-ai/flux/schnell"),
            )

            assertEquals(
                setOf("fal-ai/flux/schnell", "fal-ai/flux/dev"),
                observe().first().enabledModelIds,
            )
        }

    @Test
    fun `rate limit backoff preserves cached models, returns false while active, and clamps huge Retry-After`() =
        runTest {
            val clock = TestClock(1_000L)
            var should429 = false
            var retryAfterMs: Long? = (Long.MAX_VALUE / 1_000L) * 1_000L
            val port =
                FakeApiModelCatalogPort().apply {
                    falPageHandler = {
                        if (should429) {
                            throw ApiModelCatalogException(
                                errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                                message = "rate limited",
                                retryAfterMs = retryAfterMs,
                            )
                        }
                        ApiModelCatalogResult(listOf(fluxSchnell))
                    }
                }
            val useCase = ObserveProvidedMediaCatalogUseCase(port, FalCatalogRateLimitBackoff(clock))

            assertTrue(useCase.refresh())
            assertEquals(1, port.fetchFalCatalogPageCalls.size)

            should429 = true
            assertFalse(useCase.refresh())
            assertEquals(2, port.fetchFalCatalogPageCalls.size)
            assertEquals(ProvidedMediaCatalogLoadState.Loaded(listOf(fluxSchnell)), useCase.loadState.value)

            // Huge Retry-After must not overflow Long; clamped to 15 min max.
            clock.advanceTime(5_000L)
            assertFalse(useCase.refresh())
            assertTrue(useCase.search("flux") is ProvidedMediaSearchOutcome.BackoffActive)
            assertEquals(2, port.fetchFalCatalogPageCalls.size)

            clock.advanceTime(15 * 60_000L)
            should429 = false
            assertTrue(useCase.refresh())
            assertEquals(3, port.fetchFalCatalogPageCalls.size)
        }

    @Test
    fun `non-429 failure transitions to Failed and is not resurrected by a subsequent 429`() =
        runTest {
            val clock = TestClock(1_000L)
            var mode = "ok"
            val port =
                FakeApiModelCatalogPort().apply {
                    falPageHandler = {
                        when (mode) {
                            "ok" -> ApiModelCatalogResult(listOf(fluxSchnell))
                            "429" ->
                                throw ApiModelCatalogException(
                                    errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                                    message = "rate limited",
                                    retryAfterMs = 10_000L,
                                )
                            else ->
                                throw ApiModelCatalogException(
                                    errorCode = ApiModelCatalogErrorCode.NETWORK_ERROR,
                                    message = "offline",
                                )
                        }
                    }
                }
            val useCase = ObserveProvidedMediaCatalogUseCase(port, FalCatalogRateLimitBackoff(clock))

            assertTrue(useCase.refresh())
            assertEquals(ProvidedMediaCatalogLoadState.Loaded(listOf(fluxSchnell)), useCase.loadState.value)

            mode = "fail"
            assertFalse(useCase.refresh())
            assertEquals(ProvidedMediaCatalogLoadState.Failed, useCase.loadState.value)

            mode = "429"
            assertFalse(useCase.refresh())
            assertEquals(ProvidedMediaCatalogLoadState.Failed, useCase.loadState.value)
        }

    @Test
    fun `disable while unseeded with empty baseline records explicit disable without hiding unseen models`() =
        runTest {
            val port = FakeProvidedMediaEnabledModelsPort()
            val setEnabled = SetProvidedMediaModelEnabledUseCase(port)

            assertEquals(
                SetProvidedMediaModelEnabledOutcome.Updated,
                setEnabled.setOverride(modelId = "fal-ai/flux/schnell", enabled = false),
            )
            val state = port.getState()
            assertFalse(state.isSeeded)
            assertFalse(state.isEnabled("fal-ai/flux/schnell", setOf("fal-ai/flux/schnell", "fal-ai/other")))
            assertTrue(state.isEnabled("fal-ai/other", setOf("fal-ai/flux/schnell", "fal-ai/other")))
        }

    @Test
    fun `initial load under active backoff transitions to Failed instead of staying Loading`() =
        runTest {
            val clock = TestClock(1_000L)
            val backoff = FalCatalogRateLimitBackoff(clock)
            backoff.record(30_000L)
            val port = FakeApiModelCatalogPort()
            val useCase = ObserveProvidedMediaCatalogUseCase(port, backoff)

            assertFalse(useCase.refreshIfNotLoaded())
            assertEquals(ProvidedMediaCatalogLoadState.Failed, useCase.loadState.value)
            assertEquals(0, port.fetchFalCatalogPageCalls.size)
        }
}
