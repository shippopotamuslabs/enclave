package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.usecase.media.MediaPickerModelSource
import com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.core.testing.FakeByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1315 role-sheet wiring: enabled Fal models without presets list in
 * the Image Generation sheet for both branches, assign idempotently
 * through the media save path, and a disabled current assignment stays
 * visible marked while disabled non-current models stay hidden.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaRolePickerTest {
    private val vaultAlias = "vaulted:fal-cred-1"

    private fun catalogPort(modelsByCredential: Map<String, List<DiscoveredApiModel>>) =
        object : ApiModelCatalogPort {
            override suspend fun fetchModels(
                provider: ApiProvider,
                credential: String,
                baseUrl: String?,
            ): ApiModelCatalogResult = ApiModelCatalogResult(modelsByCredential[credential].orEmpty())

            override suspend fun fetchModel(
                provider: ApiProvider,
                credential: String,
                modelId: String,
                baseUrl: String?,
            ): DiscoveredApiModel? = null

            override suspend fun fetchFalCatalogPage(
                credential: String,
                category: String?,
                query: String?,
                status: String,
            ): ApiModelCatalogResult = ApiModelCatalogResult(modelsByCredential[credential].orEmpty())
        }

    private fun imageModel(id: String) =
        DiscoveredApiModel(id = id, name = id, isImageGenerationCapable = true, tasks = setOf(MediaTask.TEXT_TO_IMAGE))

    private fun preset(
        id: String,
        modelId: String,
        alias: String,
    ) = MediaProviderAsset(
        id = MediaProviderId(id),
        displayName = modelId,
        provider = ApiProvider.FAL,
        capability = MediaCapability.IMAGE,
        modelName = modelId,
        credentialAlias = alias,
        tasks = setOf(MediaTask.TEXT_TO_IMAGE),
    )

    private fun useCase(
        catalog: Map<String, List<DiscoveredApiModel>>,
        presets: List<MediaProviderAsset>,
        providedState: ProvidedMediaEnabledModelsState = ProvidedMediaEnabledModelsState(),
    ) = ObserveEnabledMediaPickerModelsUseCase(
        apiModelCatalogPort = catalogPort(catalog),
        mediaProviderRepository = FakeMediaProviderPort(presets),
        providedMediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort(providedState),
        byokFalMediaEnabledModelsPort = FakeByokFalMediaEnabledModelsPort(),
        backoff = com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff(
            com.browntowndev.enclave.core.testing.TestClock(),
        ),
    )

    @Test
    fun `enabled BYOK model without preset lists as an assignable synthetic row`() =
        runTest {
            val rows =
                useCase(
                    catalog = mapOf("" to emptyList(), vaultAlias to listOf(imageModel("fal-ai/flux/schnell"), imageModel("nvidia/cosmos-tti"))),
                    presets = listOf(preset("cosmos-preset", "nvidia/cosmos-tti", vaultAlias)),
                )(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE)
            val assets = rows.toMediaPickerAssets(listOf(preset("cosmos-preset", "nvidia/cosmos-tti", vaultAlias)))

            val synthetic = assets.single { it.modelName == "fal-ai/flux/schnell" }
            assertTrue(synthetic.id.startsWith(MEDIA_PICKER_ID_PREFIX), synthetic.id)
            assertEquals(vaultAlias, synthetic.credentialAlias)
            // Preset drill-in preserved: the cosmos preset keeps its own row id.
            assertTrue(assets.any { it.id == "cosmos-preset" })
        }

    @Test
    fun `enabled Provided model without preset lists with blank alias`() =
        runTest {
            val presets = listOf(preset("cosmos-preset", "nvidia/cosmos-tti", vaultAlias))
            val rows =
                useCase(
                    catalog = mapOf("" to listOf(imageModel("fal-ai/flux/dev")), vaultAlias to emptyList()),
                    presets = presets,
                )(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE)
            val provided = rows.single { it.source == MediaPickerModelSource.PROVIDED_FAL }

            val synthetic = listOf(provided).toMediaPickerAssets(presets).single()
            assertEquals("", synthetic.credentialAlias)
            assertEquals("fal-ai/flux/dev", synthetic.modelName)
        }

    @Test
    fun `current but disabled assignment stays listed marked while disabled non-current stays hidden`() =
        runTest {
            val currentPreset = preset("current-preset", "fal-ai/flux/dev", "")
            val presets = listOf(currentPreset)
            val defaults =
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.IMAGE_GENERATION,
                        mediaProviderId = MediaProviderId("current-preset"),
                    ),
                )
            val keys = currentMediaAssignmentKeys(ModelType.IMAGE_GENERATION, defaults, presets)
            assertEquals(setOf("PROVIDED_FAL::fal-ai/flux/dev"), keys)

            val rows =
                useCase(
                    catalog = mapOf("" to listOf(imageModel("fal-ai/flux/dev"), imageModel("fal-ai/flux/other"))),
                    presets = presets,
                    providedState = ProvidedMediaEnabledModelsState(enabledModelIds = emptySet(), isSeeded = true),
                )(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE, keys)

            assertTrue(rows.none { it.modelId == "fal-ai/flux/other" }, rows.toString())
            val current = rows.single { it.modelId == "fal-ai/flux/dev" }
            assertTrue(current.isCurrentAssignment)
            assertTrue(!current.isEnabled)
            val mapped = rows.toMediaPickerAssets(presets)
            assertTrue(mapped.any { it.displayName.contains("(Current)") }, mapped.toString())
        }

    @Test
    fun `assigning a synthetic BYOK selection materializes once and persists through the delegate`() =
        runTest {
            val port = FakeMediaProviderPort(listOf(preset("cosmos-preset", "nvidia/cosmos-tti", vaultAlias)))
            val save = SaveMediaProviderUseCase(port)
            val target = DefaultModelTarget.Media(MediaProviderId(mediaPickerRowId("BYOK_FAL:$vaultAlias:fal-ai/flux/schnell")))

            val first =
                materializeMediaPickerTarget(target, MediaTask.TEXT_TO_IMAGE, port.getMediaProvidersSync()) { asset ->
                    save(asset, null)
                }
            val second =
                materializeMediaPickerTarget(target, MediaTask.TEXT_TO_IMAGE, port.getMediaProvidersSync()) { asset ->
                    save(asset, null)
                }

            assertEquals(first, second)
            assertEquals(1, port.savedCalls.size)
            assertEquals(vaultAlias, port.savedCalls.single().first.credentialAlias)
            assertEquals(setOf(MediaTask.TEXT_TO_IMAGE), port.savedCalls.single().first.tasks)

            val setDefault = FakeSetDefaultModelUseCase()
            val delegate =
                SettingsAssignmentsDelegate(
                    FakeSettingsAssignmentUseCases(setDefaultModel = setDefault),
                    FakeViewModelErrorHandler(),
                )
            val state = MutableStateFlow(AssignmentDialogTransientState(isOpen = true, editingSlot = ModelType.IMAGE_GENERATION))
            delegate.onSetDefaultModel(this, state, ModelType.IMAGE_GENERATION, second)
            advanceUntilIdle()
            assertEquals(
                listOf(FakeSetDefaultModelUseCase.Args(ModelType.IMAGE_GENERATION, second)),
                setDefault.calls,
            )
        }

    @Test
    fun `assigning a synthetic Provided selection materializes with blank alias`() =
        runTest {
            val port = FakeMediaProviderPort()
            val save = SaveMediaProviderUseCase(port)
            val target = DefaultModelTarget.Media(MediaProviderId(mediaPickerRowId("PROVIDED_FAL::fal-ai/flux/dev")))

            materializeMediaPickerTarget(target, MediaTask.TEXT_TO_IMAGE, port.getMediaProvidersSync()) { asset ->
                save(asset, null)
            }

            assertEquals("", port.savedCalls.single().first.credentialAlias)
            assertEquals(ApiProvider.FAL, port.savedCalls.single().first.provider)
        }

    @Test
    fun `preset selection passes through materialization unchanged`() =
        runTest {
            val target = DefaultModelTarget.Media(MediaProviderId("cosmos-preset"))
            val resolved =
                materializeMediaPickerTarget(target, MediaTask.TEXT_TO_IMAGE, emptyList()) { asset ->
                    error("preset targets must not save: $asset")
                }
            assertEquals(target, resolved)
        }
}
