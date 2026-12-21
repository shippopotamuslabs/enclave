package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.media.ImageGenerationTarget
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelPolicy
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import javax.inject.Inject

/**
 * Resolves a local stable-diffusion assignment into a concrete on-disk launch directory and
 * [ImageGenerationTarget.LocalStableDiffusion].
 */
open class LocalStableDiffusionTargetResolver
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val utilityModelFilePort: UtilityModelFilePort,
        private val gpuCapabilityPort: GpuCapabilityPort,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
        private val selectBackend: SelectLocalImageGenerationBackendUseCase,
    ) {
        open suspend fun resolve(localConfigId: LocalModelConfigurationId): ImageGenerationTarget.LocalStableDiffusion {
            check(gpuCapabilityPort.isLocalImageGenerationSupported()) {
                LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE
            }

            val asset = requireNotNull(localModelRepository.getAssetByConfigId(localConfigId)) { NOT_DOWNLOADED }
            require(LocalImageGenerationModelPolicy.supports(asset)) { NOT_COMPATIBLE }

            val descriptor =
                requireNotNull(LocalImageGenerationModelRegistry.descriptorFor(asset)) { NOT_COMPATIBLE }

            val modelFilePath =
                requireNotNull(utilityModelFilePort.resolveLocalModelPath(asset.metadata)) { NOT_DOWNLOADED }

            val deviceCapabilities = capabilityPort.getCapabilities()
            val selection =
                selectBackend(
                    family = descriptor.family,
                    capabilities = deviceCapabilities,
                    requestedModelId = descriptor.id,
                )
            check(selection.backend != LocalImageGenerationBackendKind.NONE) {
                selection.reasons.joinToString("; ").ifBlank { LOCAL_IMAGE_GENERATION_UNSUPPORTED_MESSAGE }
            }

            val effectiveModelDir =
                when (selection.backend) {
                    LocalImageGenerationBackendKind.QNN_NPU ->
                        LocalImageGenerationPaths.resolveQnnLaunchDir(
                            resolvedStoragePath = modelFilePath,
                            family = descriptor.family,
                            relativePackSubdir = descriptor.relativeModelDir,
                        )
                    LocalImageGenerationBackendKind.CPU_MNN -> {
                        val modelsDir = parentDirPath(modelFilePath) ?: modelFilePath
                        LocalImageGenerationPaths.resolveMnnModelDir(modelsDir)
                    }
                    else -> modelFilePath
                }

            val effectiveModelId =
                selection.modelId
                    ?: descriptor.id

            return ImageGenerationTarget.LocalStableDiffusion(
                localConfigId = localConfigId,
                displayName = asset.displayLabel(),
                modelId = effectiveModelId,
                modelDir = effectiveModelDir,
                catalogSha256 = asset.metadata.sha256,
                selectedBackend = selection.backend,
                capabilities = LocalImageGenerationModelPolicy.providerCapabilitiesFor(effectiveModelId),
                deviceCapabilities = deviceCapabilities,
            )
        }

        open suspend fun resolveLaunchDir(localConfigId: LocalModelConfigurationId): String = resolve(localConfigId).modelDir

        private fun LocalModelAsset.displayLabel(): String =
            metadata.displayName.takeIf { it.isNotBlank() }
                ?: configurations.firstOrNull()?.displayName.orEmpty()

        companion object {
            const val NOT_DOWNLOADED = "Image generation model is not fully downloaded."
            const val NOT_COMPATIBLE = "Assigned local model is not compatible with image generation."
        }
    }

/**
 * Parent directory of a file [path] as a string, mirroring `java.io.File.parentFile`
 * semantics for the path shapes [LocalStableDiffusionTargetResolver] receives:
 * no separator means no parent, a root-level file's parent is the root, and any
 * other absolute path's parent is the path up to its last separator. Relative
 * paths with a separator keep `File`'s working-directory absolutization.
 */
private fun parentDirPath(path: String): String? {
    val idx = path.lastIndexOf('/')
    return when {
        idx < 0 -> null
        idx == 0 -> "/"
        path.startsWith("/") -> path.substring(0, idx)
        else -> System.getProperty("user.dir") + "/" + path.substring(0, idx)
    }
}
