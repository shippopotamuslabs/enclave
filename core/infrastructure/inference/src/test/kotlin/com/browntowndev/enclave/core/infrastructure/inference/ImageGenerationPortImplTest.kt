package com.browntowndev.enclave.core.infrastructure.inference

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.media.LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE
import com.browntowndev.enclave.core.infrastructure.inference.media.ImageGenerationPortImpl
import com.browntowndev.enclave.core.infrastructure.inference.media.local.LocalStableDiffusionGenerationResult
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationTarget
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.model.media.ReferenceImageField
import com.browntowndev.enclave.localimagegen.NativeLocalImageGenRuntime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(shadows = [ShadowFakeNativeLocalImageGenRuntime::class])
@Tag("slow")
class ImageGenerationPortImplTest {
    private val studioRepository = FakeStudioPort()
    private val mediaProviderRepository = FakeMediaProviderPort()
    private val gpuCapabilityPort = KnobbedGpuCapabilityPort(supported = true)
    private lateinit var localStableDiffusionImageGenerator: FakeLocalStableDiffusionImageGenerator
    private val falAdapter = FakeFalImageGenerationAdapter()
    private val apiModelCatalog = RecordingApiModelCatalogPort()
    private lateinit var port: ImageGenerationPortImpl

    @BeforeEach
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val runtime = NativeLocalImageGenRuntime(context)
        localStableDiffusionImageGenerator = FakeLocalStableDiffusionImageGenerator(context, runtime)
        port = buildPort()
        studioRepository.mediaBytes["cache://reference.png"] = "png".toByteArray()
    }

    private fun buildPort(): ImageGenerationPortImpl =
        ImageGenerationPortImpl(
            studioRepository = studioRepository,
            mediaProviderRepository = mediaProviderRepository,
            gpuCapabilityPort = gpuCapabilityPort,
            localStableDiffusionImageGenerator = localStableDiffusionImageGenerator,
            falAdapter = falAdapter,
            apiModelCatalog = apiModelCatalog,
        )

    @Test
    fun generateImage_nonFalProvider_returnsUnsupportedFailure() =
        runTest {
            mediaProviderRepository.emitProviders(listOf(provider(ApiProvider.OPENAI)))

            val result = port.generateImage("prompt", remoteTarget(), ImageGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is UnsupportedOperationException)
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateImage_vaultedFalProvider_passesCredentialId() =
        runTest {
            val falProvider =
                provider(ApiProvider.FAL, modelName = "fal-ai/flux-pro/kontext", credentialAlias = "vaulted:cred-3")
            mediaProviderRepository.emitProviders(listOf(falProvider))
            falAdapter.result = Result.success(listOf("fal".toByteArray()))

            val result = port.generateImage("draw", remoteTarget(), ImageGenerationSettings())

            assertTrue(result.isSuccess)
            assertEquals("cred-3", falAdapter.calls.single().vaultCredentialId)
        }

    @Test
    fun generateImage_falProviderWithoutSelectedModel_returnsConfigFailureWithoutCallingAdapter() =
        runTest {
            // ENC-950: an unselected fal model is a visible configuration
            // failure; no default model is substituted and no request runs.
            val falProvider = provider(ApiProvider.FAL, modelName = null).copy(tasks = setOf(MediaTask.EDIT_IMAGE))
            mediaProviderRepository.emitProviders(listOf(falProvider))

            val settings = ImageGenerationSettings(referenceImageUri = "cache://reference.png")

            val result = port.generateImage("draw", remoteTarget(), settings)

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No fal model selected") == true,
            )
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateImage_falBlankModelWithReference_returnsConfigFailureBeforeTaskCheck() =
        runTest {
            // PR-Agent B: the config check runs before the reference/task
            // check, so a blank model with a reference image surfaces the
            // configuration error, not a misleading task-support message.
            val falProvider =
                provider(ApiProvider.FAL, modelName = null).copy(tasks = setOf(MediaTask.TEXT_TO_IMAGE))
            mediaProviderRepository.emitProviders(listOf(falProvider))

            val settings = ImageGenerationSettings(referenceImageUri = "cache://reference.png")

            val result = port.generateImage("draw", remoteTarget(), settings)

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No fal model selected") == true,
            )
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateImage_falProviderBlankModelName_returnsConfigFailureWithoutCallingAdapter() =
        runTest {
            val falProvider = provider(ApiProvider.FAL, modelName = "  ")
            mediaProviderRepository.emitProviders(listOf(falProvider))

            val result = port.generateImage("draw", remoteTarget(), ImageGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No fal model selected") == true,
            )
            assertTrue(falAdapter.calls.isEmpty())
        }

    @Test
    fun generateImage_falProviderWithReference_forwardsSchemaReferenceImageField() =
        runTest {
            withRecordingDebugLog { logging ->
                val falProvider =
                    provider(ApiProvider.FAL, modelName = "vendor/custom")
                        .copy(tasks = setOf(MediaTask.EDIT_IMAGE))
                mediaProviderRepository.emitProviders(listOf(falProvider))
                val descriptor = ReferenceImageField(name = "image", nestedUrlObject = true)
                apiModelCatalog.models["vendor/custom" to null] =
                    DiscoveredApiModel(
                        id = "vendor/custom",
                        inputSchema = ModelGenerationInputSchema(referenceImageField = descriptor),
                    )
                falAdapter.result = Result.success(listOf("fal".toByteArray()))

                val settings = ImageGenerationSettings(referenceImageUri = "cache://reference.png")

                val result = port.generateImage("draw", remoteTarget(), settings)

                assertTrue(result.isSuccess)
                val call = falAdapter.calls.single()
                assertEquals("vendor/custom", call.modelId)
                assertEquals(descriptor, call.referenceImageField)
                assertTrue(call.referenceImage?.contentEquals("png".toByteArray()) == true)
                assertEquals(true, call.supportsEdit)
                assertTrue(logging.warningCalls.isEmpty())
            }
        }

    @Test
    fun generateImage_vaultedFalProviderWithReference_forwardsVaultAliasToCatalog() =
        runTest {
            val falProvider =
                provider(
                    provider = ApiProvider.FAL,
                    modelName = "fal-ai/nano-banana/edit",
                    credentialAlias = "vaulted:cred-9",
                ).copy(tasks = setOf(MediaTask.EDIT_IMAGE))
            mediaProviderRepository.emitProviders(listOf(falProvider))
            val descriptor = ReferenceImageField(name = "image_urls", nestedUrlObject = false, isArray = true)
            apiModelCatalog.models["fal-ai/nano-banana/edit" to null] =
                DiscoveredApiModel(
                    id = "fal-ai/nano-banana/edit",
                    inputSchema = ModelGenerationInputSchema(referenceImageField = descriptor),
                )
            falAdapter.result = Result.success(listOf("fal".toByteArray()))

            val result =
                port.generateImage(
                    "draw",
                    remoteTarget(),
                    ImageGenerationSettings(referenceImageUri = "cache://reference.png"),
                )

            assertTrue(result.isSuccess)
            assertEquals(descriptor, falAdapter.calls.single().referenceImageField)
            assertEquals("vaulted:cred-9", apiModelCatalog.fetchModelCalls.single().credential)
        }

    @Test
    fun generateImage_falUnavailableDescriptor_logsVisibleDegradationWarning() =
        runTest {
            withRecordingDebugLog { logging ->
                // ENC-950 fix round 2 (item 1): normal descriptor absence is
                // visible degradation, not silent — one warning naming the
                // model and the flat default, then generation proceeds.
                val falProvider =
                    provider(ApiProvider.FAL, modelName = "vendor/custom", credentialAlias = "vaulted:cred-secret")
                        .copy(tasks = setOf(MediaTask.EDIT_IMAGE))
                mediaProviderRepository.emitProviders(listOf(falProvider))
                falAdapter.result = Result.success(listOf("fal".toByteArray()))

                val settings = ImageGenerationSettings(referenceImageUri = "cache://reference.png")

                val result = port.generateImage("draw", remoteTarget(), settings)

                assertTrue(result.isSuccess)
                val call = falAdapter.calls.single()
                assertEquals("vendor/custom", call.modelId)
                assertEquals(null, call.referenceImageField)
                val warning = logging.warningCalls.single()
                assertTrue(warning.second.contains("descriptor unavailable"))
                assertTrue(warning.second.contains("vendor/custom"))
                assertTrue(warning.second.contains("flat image_url default"))
                assertTrue(!warning.second.contains("vaulted:cred-secret"))
                assertTrue(!warning.second.contains("cred-secret"))
                assertEquals("vaulted:cred-secret", apiModelCatalog.fetchModelCalls.single().credential)
            }
        }

    @Test
    fun generateImage_falSchemaLookupFailure_logsWarningAndForwardsNullDescriptor() =
        runTest {
            withRecordingDebugLog { logging ->
                // ENC-950 fix round: a failed schema lookup must not be
                // swallowed silently — it logs model/provider/error-message
                // (never credential identifiers) and generation proceeds with the
                // adapter's flat default (null descriptor).
                val falProvider =
                    provider(ApiProvider.FAL, modelName = "vendor/custom")
                        .copy(tasks = setOf(MediaTask.EDIT_IMAGE))
                mediaProviderRepository.emitProviders(listOf(falProvider))
                apiModelCatalog.failure = IllegalStateException("boom")
                falAdapter.result = Result.success(listOf("fal".toByteArray()))

                val settings = ImageGenerationSettings(referenceImageUri = "cache://reference.png")

                val result = port.generateImage("draw", remoteTarget(), settings)

                assertTrue(result.isSuccess)
                val call = falAdapter.calls.single()
                assertEquals("vendor/custom", call.modelId)
                assertEquals(null, call.referenceImageField)
                val warning = logging.warningCalls.single()
                assertTrue(warning.second.contains("vendor/custom"))
                assertTrue(warning.second.contains("boom"))
                assertEquals("", apiModelCatalog.fetchModelCalls.single().credential)
                assertTrue(!warning.second.contains("alias"))
            }
        }

    @Test
    fun generateImage_unsupportedProvider_returnsFailure() =
        runTest {
            mediaProviderRepository.emitProviders(listOf(provider(ApiProvider.ANTHROPIC)))

            val result = port.generateImage("prompt", remoteTarget(), ImageGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is UnsupportedOperationException)
        }

    @Test
    fun generateImage_remoteTarget_providerNotFound_returnsFailure() =
        runTest {
            mediaProviderRepository.emitProviders(emptyList())

            val result = port.generateImage("prompt", remoteTarget(), ImageGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message?.contains("Assigned media provider not found") == true)
        }

    @Test
    fun generateImage_localTarget_readsEveryGeneratedOutput() =
        runTest {
            val target = localTarget()
            localStableDiffusionImageGenerator.result =
                Result.success(
                    LocalStableDiffusionGenerationResult(
                        outputFileReferences = listOf("/cache/bonsai-0.png", "/cache/bonsai-1.png"),
                        width = 512,
                        height = 512,
                        backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    ),
                )
            studioRepository.mediaBytes["/cache/bonsai-0.png"] = "img-0".toByteArray()
            studioRepository.mediaBytes["/cache/bonsai-1.png"] = "img-1".toByteArray()

            val result = port.generateImage("bonsai", target, ImageGenerationSettings(imageResolution = "512x512"))

            assertTrue(result.isSuccess)
            assertEquals(2, result.getOrThrow().size)
            assertArrayEquals("img-0".toByteArray(), result.getOrThrow()[0])
            assertArrayEquals("img-1".toByteArray(), result.getOrThrow()[1])
        }

    @Test
    fun generateImage_localTarget_propagatesGeneratorFailure() =
        runTest {
            val target = localTarget()
            localStableDiffusionImageGenerator.result =
                Result.failure(IllegalStateException("Local image generation failed."))

            val result = port.generateImage("bonsai", target, ImageGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message == "Local image generation failed.")
        }

    @Test
    fun generateImage_unsupportedDevice_rejectsLocalTargetBeforeNativeGeneration() =
        runTest {
            gpuCapabilityPort.supported = false

            val result = port.generateImage("bonsai", localTarget(), ImageGenerationSettings())

            assertTrue(result.isFailure)
            assertEquals(LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE, result.exceptionOrNull()?.message)
            assertTrue(localStableDiffusionImageGenerator.calls.isEmpty())
        }

    private fun remoteTarget(): ImageGenerationTarget.Remote =
        ImageGenerationTarget.Remote(
            providerAssetId = MediaProviderId("provider"),
            providerDisplayName = "Provider",
        )

    private fun localTarget(): ImageGenerationTarget.LocalStableDiffusion =
        ImageGenerationTarget.LocalStableDiffusion(
            localConfigId = LocalModelConfigurationId("sd15-local-config"),
            displayName = "Stable Diffusion 1.5",
            modelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
            modelDir = DownloadedModelPath("/models"),
            catalogSha256 = "sha",
            selectedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
            capabilities =
                ProviderCapabilities(
                    supportedAspectRatios = listOf(AspectRatio.ONE_ONE),
                    supportedImageQualities = listOf(GenerationQuality.SPEED),
                    supportedImageResolutions = listOf("512x512"),
                    supportedVideoQualities = emptyList(),
                    supportedVideoResolutions = emptyList(),
                    supportedVideoDurations = emptyList(),
                    supportsVideo = false,
                ),
            deviceCapabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    recommendedBackend =
                        com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId =
                        com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                ),
        )

    private fun provider(
        provider: ApiProvider,
        modelName: String? = "custom-model",
        credentialAlias: String = "alias",
    ): MediaProviderAsset =
        MediaProviderAsset(
            id = MediaProviderId("provider"),
            displayName = provider.displayName,
            provider = provider,
            capability = MediaCapability.IMAGE,
            modelName = modelName,
            credentialAlias = credentialAlias,
        )

    @Test
    fun generateImage_localTarget_generationCount3_generatesSequentially() =
        runTest {
            val target = localTarget()
            val settings = ImageGenerationSettings(generationCount = 3)
            localStableDiffusionImageGenerator.resultQueue.addAll(
                listOf(
                    Result.success(
                        LocalStableDiffusionGenerationResult(
                            outputFileReferences = listOf("/cache/bonsai-0.png"),
                            width = 512,
                            height = 512,
                            backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                        ),
                    ),
                    Result.success(
                        LocalStableDiffusionGenerationResult(
                            outputFileReferences = listOf("/cache/bonsai-1.png"),
                            width = 512,
                            height = 512,
                            backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                        ),
                    ),
                    Result.success(
                        LocalStableDiffusionGenerationResult(
                            outputFileReferences = listOf("/cache/bonsai-2.png"),
                            width = 512,
                            height = 512,
                            backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                        ),
                    ),
                ),
            )
            studioRepository.mediaBytes["/cache/bonsai-0.png"] = "img-0".toByteArray()
            studioRepository.mediaBytes["/cache/bonsai-1.png"] = "img-1".toByteArray()
            studioRepository.mediaBytes["/cache/bonsai-2.png"] = "img-2".toByteArray()

            val result = port.generateImage("bonsai", target, settings)

            assertTrue(result.isSuccess)
            assertEquals(3, result.getOrThrow().size)
            assertEquals(3, localStableDiffusionImageGenerator.calls.size)
            assertTrue(
                localStableDiffusionImageGenerator.calls.all {
                    it.prompt == "bonsai" && it.target == target && it.settings.generationCount == 1
                },
            )
        }

    @Test
    fun `generateImage SD15 local target propagates correct parameters`() =
        runTest {
            val target = localTarget()
            val settings = ImageGenerationSettings(imageResolution = "512x512")
            localStableDiffusionImageGenerator.result =
                Result.success(
                    LocalStableDiffusionGenerationResult(
                        outputFileReferences = listOf("/cache/bonsai-0.png"),
                        width = 512,
                        height = 512,
                        backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    ),
                )
            studioRepository.mediaBytes["/cache/bonsai-0.png"] = "img".toByteArray()

            val result = port.generateImage("bonsai", target, settings)

            assertTrue(result.isSuccess)
            val call = localStableDiffusionImageGenerator.calls.single()
            assertEquals("512x512", call.settings.imageResolution)
            assertEquals("bonsai", call.prompt)
            assertEquals(target, call.target)
            assertEquals(settings, call.settings)
        }

    @Test
    fun `generateImage SDXL local target propagates correct parameters`() =
        runTest {
            val target =
                localTarget().copy(
                    modelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SDXL_QNN,
                    capabilities =
                        ProviderCapabilities(
                            supportedAspectRatios = listOf(AspectRatio.ONE_ONE),
                            supportedImageQualities = listOf(GenerationQuality.SPEED),
                            supportedImageResolutions = listOf("1024x1024"),
                            supportedImageSteps = listOf(8, 12, 16, 20, 24, 30),
                            defaultImageStep = 8,
                            supportedVideoQualities = emptyList(),
                            supportedVideoResolutions = emptyList(),
                            supportedVideoDurations = emptyList(),
                            supportsVideo = false,
                        ),
                )
            val settings = ImageGenerationSettings(imageResolution = "1024x1024", diffusionSteps = 8)
            localStableDiffusionImageGenerator.result =
                Result.success(
                    LocalStableDiffusionGenerationResult(
                        outputFileReferences = listOf("/cache/sdxl-0.png"),
                        width = 1024,
                        height = 1024,
                        backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    ),
                )
            studioRepository.mediaBytes["/cache/sdxl-0.png"] = "img".toByteArray()

            val result = port.generateImage("bonsai", target, settings)

            assertTrue(result.isSuccess)
            val call = localStableDiffusionImageGenerator.calls.single()
            assertEquals("1024x1024", call.settings.imageResolution)
            assertEquals(8, call.settings.diffusionSteps)
            assertEquals("bonsai", call.prompt)
            assertEquals(target, call.target)
            assertEquals(settings, call.settings)
        }

    @Test
    fun generateImage_localTarget_multiCountFailure_returnsPartialResults() =
        runTest {
            val target = localTarget()
            val settings = ImageGenerationSettings(generationCount = 3)
            localStableDiffusionImageGenerator.resultQueue.addAll(
                listOf(
                    Result.success(
                        LocalStableDiffusionGenerationResult(
                            outputFileReferences = listOf("/cache/bonsai-0.png"),
                            width = 512,
                            height = 512,
                            backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                        ),
                    ),
                    Result.failure(IllegalStateException("Local image generation failed on image 2")),
                ),
            )
            studioRepository.mediaBytes["/cache/bonsai-0.png"] = "img-0".toByteArray()

            val result = port.generateImage("bonsai", target, settings)

            assertTrue(result.isSuccess)
            assertEquals(1, result.getOrThrow().size)
            assertArrayEquals("img-0".toByteArray(), result.getOrThrow().single())
            assertEquals(2, localStableDiffusionImageGenerator.calls.size)
            assertTrue(
                localStableDiffusionImageGenerator.calls.all {
                    it.prompt == "bonsai" && it.target == target && it.settings.generationCount == 1
                },
            )
        }

    @Test
    fun `generateImage Juggernaut IMAGE_EDIT local target propagates correct parameters`() =
        runTest {
            val target =
                localTarget().copy(
                    localConfigId = LocalModelConfigurationId("juggernaut-local-config"),
                    modelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.JUGGERNAUT_XL_QNN,
                    capabilities =
                        ProviderCapabilities(
                            supportedAspectRatios = listOf(AspectRatio.ONE_ONE),
                            supportedImageQualities = emptyList(),
                            supportedImageResolutions = listOf("1024x1024"),
                            supportedImageSteps = listOf(20, 22, 24, 26, 28, 30),
                            defaultImageStep = 24,
                            supportedVideoQualities = emptyList(),
                            supportedVideoResolutions = emptyList(),
                            supportedVideoDurations = emptyList(),
                            supportsVideo = false,
                        ),
                )
            val settings = ImageGenerationSettings(imageResolution = "1024x1024", diffusionSteps = 24)
            localStableDiffusionImageGenerator.result =
                Result.success(
                    LocalStableDiffusionGenerationResult(
                        outputFileReferences = listOf("/cache/juggernaut-0.png"),
                        width = 1024,
                        height = 1024,
                        backend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    ),
                )
            studioRepository.mediaBytes["/cache/juggernaut-0.png"] = "img".toByteArray()

            val result = port.generateImage("bonsai", target, settings)

            assertTrue(result.isSuccess)
            val call = localStableDiffusionImageGenerator.calls.single()
            assertEquals("1024x1024", call.settings.imageResolution)
            assertEquals(24, call.settings.diffusionSteps)
        }
}
