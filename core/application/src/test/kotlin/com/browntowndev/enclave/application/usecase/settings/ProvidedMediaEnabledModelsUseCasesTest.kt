package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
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
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog)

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
            catalog.fetchModelsFailure = IllegalStateException("offline")
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog)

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
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog)
            assertTrue(useCase.refresh())

            catalog.fetchModelsFailure = IllegalStateException("offline")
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
            val useCase = ObserveProvidedMediaCatalogUseCase(catalog)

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
                object : ApiModelCatalogPort {
                    override suspend fun fetchModels(
                        provider: ApiProvider,
                        credential: String,
                        baseUrl: String?,
                    ): ApiModelCatalogResult {
                        fetchCount++
                        fetchStarted.complete(Unit)
                        releaseFetch.await()
                        return ApiModelCatalogResult(models = listOf(fluxSchnell))
                    }

                    override suspend fun fetchModel(
                        provider: ApiProvider,
                        credential: String,
                        modelId: String,
                        baseUrl: String?,
                    ): DiscoveredApiModel? = null
                }
            val useCase = ObserveProvidedMediaCatalogUseCase(gatedCatalog)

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
}
