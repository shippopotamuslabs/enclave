package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.port.repository.byokFalMediaEnabledKey
import com.browntowndev.enclave.core.testing.FakeByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1315 regressions for the picker data source: an enabled Fal model with
 * no preset row appears for both the Provided and BYOK branches, disabled
 * models stay hidden, and a disabled current assignment stays listed marked.
 */
class ObserveEnabledMediaPickerModelsUseCaseTest {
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
        }

    private fun imageModel(id: String) =
        DiscoveredApiModel(
            id = id,
            name = id,
            isImageGenerationCapable = true,
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
        )

    private fun presetRow() =
        MediaProviderAsset(
            id = MediaProviderId("cosmos-tti-preset"),
            displayName = "Cosmos 3 Super TTI",
            provider = ApiProvider.FAL,
            capability = MediaCapability.IMAGE,
            modelName = "nvidia/cosmos-3-super/text-to-image",
            credentialAlias = vaultAlias,
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
        )

    private fun useCase(
        catalog: Map<String, List<DiscoveredApiModel>>,
        providedState: ProvidedMediaEnabledModelsState = ProvidedMediaEnabledModelsState(),
        byokState: ProvidedMediaEnabledModelsState = ProvidedMediaEnabledModelsState(),
        presets: List<MediaProviderAsset> = listOf(presetRow()),
    ) = ObserveEnabledMediaPickerModelsUseCase(
        apiModelCatalogPort = catalogPort(catalog),
        mediaProviderRepository = FakeMediaProviderPort(presets),
        providedMediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort(providedState),
        byokFalMediaEnabledModelsPort = FakeByokFalMediaEnabledModelsPort(byokState),
    )

    @Test
    fun `enabled BYOK Fal image model with no preset appears`() =
        runTest {
            val noPreset = imageModel("fal-ai/flux/schnell")
            val rows =
                useCase(
                    catalog = mapOf("" to emptyList(), vaultAlias to listOf(noPreset)),
                )(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE)

            val row = rows.single { it.source == MediaPickerModelSource.BYOK_FAL }
            assertEquals(noPreset.id, row.modelId)
            assertEquals(vaultAlias, row.credentialAlias)
            assertTrue(row.presetAssetIds.isEmpty())
            assertTrue(row.isEnabled)
        }

    @Test
    fun `enabled Enclave Cloud Fal image model with no preset appears with blank alias`() =
        runTest {
            val noPreset = imageModel("fal-ai/flux/dev")
            val rows =
                useCase(catalog = mapOf("" to listOf(noPreset), vaultAlias to emptyList()))(
                    MediaCapability.IMAGE,
                    MediaTask.TEXT_TO_IMAGE,
                )

            val row = rows.single { it.source == MediaPickerModelSource.PROVIDED_FAL }
            assertEquals(noPreset.id, row.modelId)
            assertEquals("", row.credentialAlias)
            assertTrue(row.isEnabled)
        }

    @Test
    fun `seeded disabled models stay hidden unless they are the current assignment`() =
        runTest {
            val model = imageModel("fal-ai/flux/dev")
            val useCase =
                useCase(
                    catalog = mapOf("" to listOf(model), vaultAlias to emptyList()),
                    providedState = ProvidedMediaEnabledModelsState(enabledModelIds = emptySet(), isSeeded = true),
                )

            val hidden = useCase(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE)
            assertTrue(hidden.none { it.modelId == model.id }, hidden.toString())

            val currentKey = "PROVIDED_FAL::${model.id}"
            val marked =
                useCase(
                    MediaCapability.IMAGE,
                    MediaTask.TEXT_TO_IMAGE,
                    currentAssignmentKeys = setOf(currentKey),
                )
            val row = marked.single { it.modelId == model.id }
            assertFalse(row.isEnabled)
            assertTrue(row.isCurrentAssignment)
        }

    @Test
    fun `unseeded BYOK state enables newly discovered models and seeded state is keyed per credential`() =
        runTest {
            val model = imageModel("fal-ai/flux/schnell")
            val key = byokFalMediaEnabledKey(vaultAlias, model.id)

            val unseeded =
                useCase(catalog = mapOf("" to emptyList(), vaultAlias to listOf(model)))(
                    MediaCapability.IMAGE,
                    MediaTask.TEXT_TO_IMAGE,
                )
            assertTrue(unseeded.any { it.modelId == model.id && it.isEnabled })

            val seededOut =
                useCase(
                    catalog = mapOf("" to emptyList(), vaultAlias to listOf(model)),
                    byokState = ProvidedMediaEnabledModelsState(enabledModelIds = setOf(key), isSeeded = true),
                )(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE)
            assertTrue(seededOut.any { it.modelId == model.id })

            val seededEmpty =
                useCase(
                    catalog = mapOf("" to emptyList(), vaultAlias to listOf(model)),
                    byokState = ProvidedMediaEnabledModelsState(enabledModelIds = emptySet(), isSeeded = true),
                )(MediaCapability.IMAGE, MediaTask.TEXT_TO_IMAGE)
            assertTrue(seededEmpty.none { it.modelId == model.id })
        }

    @Test
    fun `task filter excludes models without the required task`() =
        runTest {
            val videoOnly =
                DiscoveredApiModel(
                    id = "fal-ai/video/model",
                    name = "Video",
                    isVideoGenerationCapable = true,
                    tasks = setOf(MediaTask.TEXT_TO_VIDEO),
                )
            val rows =
                useCase(catalog = mapOf("" to listOf(videoOnly), vaultAlias to emptyList()))(
                    MediaCapability.IMAGE,
                    MediaTask.TEXT_TO_IMAGE,
                )

            assertTrue(rows.none { it.modelId == videoOnly.id })
        }

    @Test
    fun `opening picker issues one bounded call per category and stops immediately on 429`() =
        runTest {
            val calls = mutableListOf<Pair<String, String?>>()
            val port =
                object : ApiModelCatalogPort {
                    override suspend fun fetchModels(
                        provider: ApiProvider,
                        credential: String,
                        baseUrl: String?,
                    ): ApiModelCatalogResult = error("unexpected fetchModels")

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
                    ): ApiModelCatalogResult {
                        calls += credential to category
                        return ApiModelCatalogResult(listOf(imageModel("fal-ai/$category")))
                    }
                }
            val uc =
                ObserveEnabledMediaPickerModelsUseCase(
                    apiModelCatalogPort = port,
                    mediaProviderRepository = FakeMediaProviderPort(listOf(presetRow())),
                    providedMediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort(),
                    byokFalMediaEnabledModelsPort = FakeByokFalMediaEnabledModelsPort(),
                )

            uc(MediaCapability.IMAGE, requiredTask = null)
            assertEquals(
                listOf(
                    "" to "text-to-image",
                    "" to "image-to-image",
                    vaultAlias to "text-to-image",
                    vaultAlias to "image-to-image",
                ),
                calls,
            )

            val rateLimitedCalls = mutableListOf<Pair<String, String?>>()
            val rateLimitedPort =
                object : ApiModelCatalogPort {
                    override suspend fun fetchModels(
                        provider: ApiProvider,
                        credential: String,
                        baseUrl: String?,
                    ): ApiModelCatalogResult = error("unexpected")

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
                    ): ApiModelCatalogResult {
                        rateLimitedCalls += credential to category
                        throw com.browntowndev.enclave.application.port.repository.ApiModelCatalogException(
                            errorCode = com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.RATE_LIMITED,
                            message = "429",
                            retryAfterMs = 10_000L,
                        )
                    }
                }
            val rateLimitedUc =
                ObserveEnabledMediaPickerModelsUseCase(
                    apiModelCatalogPort = rateLimitedPort,
                    mediaProviderRepository = FakeMediaProviderPort(emptyList()),
                    providedMediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort(),
                    byokFalMediaEnabledModelsPort = FakeByokFalMediaEnabledModelsPort(),
                )
            rateLimitedUc(MediaCapability.IMAGE, requiredTask = null)
            assertEquals(listOf("" to "text-to-image"), rateLimitedCalls)
        }
}
