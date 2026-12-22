package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeQnnModelDirectoryPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests (ENC-789 slice 2, ENC-1024) pinning the CPU-MNN parent-directory
 * derivation the resolver obtains from `QnnModelDirectoryPort`: the fake port mirrors the
 * production parent join, and these cases pin the edge derivations end to end through
 * [LocalStableDiffusionTargetResolver.resolve]. The production derivation itself is pinned
 * in infrastructure (`LocalImageGenerationPathsTest` / `QnnModelDirectoryImplTest`).
 */
@Tag("characterization")
class LocalStableDiffusionTargetResolverCharacterizationTest {
    private val configId = LocalModelConfigurationId("sd15-local-config")

    @Test
    fun `cpu mnn model file at filesystem root resolves launch dir under root`() =
        runTest {
            val target = resolverWith(modelFilePath = "/stable-diffusion-v1-5-Q4_0.gguf").resolve(configId)

            assertEquals("/sd15-cpu", target.modelDir.raw)
            assertEquals(LocalImageGenerationBackendKind.CPU_MNN, target.selectedBackend)
        }

    @Test
    fun `cpu mnn model file with no directory component falls back to the file path as parent`() =
        runTest {
            val target = resolverWith(modelFilePath = "stable-diffusion-v1-5-Q4_0.gguf").resolve(configId)

            // Current implicit behavior: a bare file name has no parent, so the file path
            // itself becomes the parent and the domain resolver absolutizes it against
            // the process working directory when building the launch dir.
            assertEquals(
                java.io.File("stable-diffusion-v1-5-Q4_0.gguf/sd15-cpu").absolutePath,
                target.modelDir.raw,
            )
        }

    @Test
    fun `cpu mnn nested absolute model path resolves launch dir beside the model file`() =
        runTest {
            val target =
                resolverWith(modelFilePath = "/data/files/models/stable-diffusion-v1-5-Q4_0.gguf")
                    .resolve(configId)

            assertEquals("/data/files/models/sd15-cpu", target.modelDir.raw)
        }

    private fun resolverWith(modelFilePath: String): LocalStableDiffusionTargetResolver {
        val localModelRepository =
            FakeLocalModelPort().apply { seedAssetForConfig(configId, sd15Asset()) }
        return LocalStableDiffusionTargetResolver(
            localModelRepository = localModelRepository,
            utilityModelFilePort = FakeUtilityModelFile().apply { localModelPath = DownloadedModelPath(modelFilePath) },
            gpuCapabilityPort = FakeGpuCapability().apply { localImageGenerationSupported = true },
            capabilityPort =
                FakeLocalImageGenerationCapability().apply {
                    capabilities =
                        LocalImageGenerationCapabilities(
                            npuAvailable = LocalImageGenTriState.NO,
                            sd15NpuSupported = LocalImageGenTriState.NO,
                            sd15CpuSupported = LocalImageGenTriState.YES,
                            sdxlNpuSupported = LocalImageGenTriState.NO,
                            recommendedBackend = LocalImageGenerationBackendKind.CPU_MNN,
                            recommendedModelId = LocalImageGenerationModelId.SD15_CPU,
                            diagnostics = emptyList(),
                        )
                },
            selectBackend = SelectLocalImageGenerationBackendUseCase(),
            qnnModelDirectoryPort = FakeQnnModelDirectoryPort(),
        )
    }

    private fun sd15Asset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("sd15-model"),
                    displayName = "Stable Diffusion 1.5",
                    huggingFaceModelName = "gpustack/stable-diffusion-v1-5-GGUF",
                    remoteFileName = "stable-diffusion-v1-5-Q4_0.gguf",
                    localFileName = "stable-diffusion-v1-5-Q4_0.gguf",
                    sha256 = LocalImageGenerationModelRegistry.SD15_QNN_SHA256,
                    sizeInBytes = 1_747_190_784L,
                    modelFileFormat = ModelFileFormat.GGUF,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = configId,
                        localModelId = LocalModelId("sd15-model"),
                        displayName = "Stable Diffusion 1.5",
                        maxTokens = 0,
                        contextWindow = 0,
                        temperature = 0.0,
                        topP = 1.0,
                        topK = 1,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                        defaultAssignments = listOf(ModelType.IMAGE_GENERATION),
                    ),
                ),
        )
}
