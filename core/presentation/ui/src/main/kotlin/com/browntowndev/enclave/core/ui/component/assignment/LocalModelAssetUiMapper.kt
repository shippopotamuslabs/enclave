package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.domain.model.media.LocalStableDiffusionModelPolicy
import javax.inject.Inject

private object LocalModelAssetConstants {
    val dashGgufRegex = Regex("-GGUF$", RegexOption.IGNORE_CASE)
    val dotGgufRegex = Regex("\\.gguf$", RegexOption.IGNORE_CASE)
    val dotLitertlmRegex = Regex("\\.litertlm$", RegexOption.IGNORE_CASE)
    val dotBinRegex = Regex("\\.bin$", RegexOption.IGNORE_CASE)
    val dotOnnxRegex = Regex("\\.onnx$", RegexOption.IGNORE_CASE)
    val dotTxtRegex = Regex("\\.txt$", RegexOption.IGNORE_CASE)
}

class LocalModelAssetUiMapper
    @Inject
    constructor() {
        fun map(asset: LocalModelAsset): LocalModelAssetUi {
            val rawName = asset.metadata.huggingFaceModelName
            val parts = rawName.split("/")
            val providerName = if (parts.size >= 2) parts[0] else "Unknown"
            val modelNamePart = if (parts.size >= 2) parts.drop(1).joinToString("/") else rawName

            val format = localModelFormat(asset.metadata.modelFileFormat)
            val cleanName = localModelCleanName(modelNamePart)

            val friendlyName =
                asset.metadata.displayName.ifBlank {
                    cleanName.ifBlank { rawName }
                }

            val isImageGenerationCapable =
                LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED &&
                    LocalStableDiffusionModelPolicy.supports(asset)

            // Single diffusion-identity signal for pickers: the registry descriptor's pack id
            // when the persisted SHA matches a pin, else the pack id for a catalog config id
            // the asset still carries. Non-null marks the asset as a diffusion model.
            val imageGenerationPackId = localImageGenerationPackId(asset)

            // The persisted local registry drops each config's defaultAssignments, so derive the
            // image-gen slot membership from the descriptor; otherwise SD/SDXL/Juggernaut never
            // surface as assignable options for the Image Generation / Image Edit roles.
            val imageGenSlots = localImageGenSlots(asset = asset, isImageGenerationCapable = isImageGenerationCapable)
            val configurations =
                asset.configurations.map { config ->
                    val mapped = mapConfig(config)
                    if (mapped.defaultAssignments.isEmpty() && imageGenSlots.isNotEmpty()) {
                        mapped.copy(defaultAssignments = imageGenSlots.map { it.toAssignmentUi() })
                    } else {
                        mapped
                    }
                }

            return LocalModelAssetUi(
                metadataId = asset.metadata.id.value,
                huggingFaceModelName = rawName,
                friendlyName = friendlyName,
                providerName = providerName,
                format = format,
                remoteFileName = asset.metadata.remoteFileName,
                sizeInBytes = asset.metadata.sizeInBytes,
                configurations = configurations,
                isMultimodal = asset.metadata.isMultimodal,
                isImageGenerationCapable = isImageGenerationCapable,
                imageGenerationPackId = imageGenerationPackId,
                isSoftDeleted = asset.isSoftDeleted,
            )
        }

        private fun localModelFormat(format: ModelFileFormat): String =
            when (format) {
                ModelFileFormat.GGUF -> ModelFileFormat.GGUF.apiValue
                ModelFileFormat.LITERTLM, ModelFileFormat.LITERT_ALIAS -> "LiteRT"
                ModelFileFormat.BIN -> "BIN"
                ModelFileFormat.ONNX -> "ONNX"
                ModelFileFormat.SAFETENSORS -> "SAFETENSORS"
                ModelFileFormat.TXT -> "TXT"
            }

        private fun localModelCleanName(modelNamePart: String): String =
            modelNamePart
                .replace(LocalModelAssetConstants.dashGgufRegex, "")
                .replace(LocalModelAssetConstants.dotGgufRegex, "")
                .replace(LocalModelAssetConstants.dotLitertlmRegex, "")
                .replace(LocalModelAssetConstants.dotBinRegex, "")
                .replace(LocalModelAssetConstants.dotOnnxRegex, "")
                .replace(LocalModelAssetConstants.dotTxtRegex, "")
                .replace("-", " ")

        private fun localImageGenerationPackId(asset: LocalModelAsset): String? =
            LocalImageGenerationModelRegistry.descriptorFor(asset)?.packId
                ?: asset.configurations.firstNotNullOfOrNull { config ->
                    LocalImageGenerationModelRegistry.packIdForConfigId(config.id.value)
                }

        private fun localImageGenSlots(
            asset: LocalModelAsset,
            isImageGenerationCapable: Boolean,
        ) =
            if (isImageGenerationCapable) {
                LocalImageGenerationModelRegistry.assignableSlotsFor(asset)
            } else {
                emptyList()
            }

        fun mapConfig(config: LocalModelConfiguration): LocalModelConfigUi =
            LocalModelConfigUi(
                id = config.id.value,
                localModelId = config.localModelId.value,
                displayName = config.displayName,
                maxTokens = config.maxTokens.toString(),
                contextWindow = config.contextWindow.toString(),
                temperature = config.temperature,
                topP = config.topP,
                topK = config.topK?.toString() ?: "",
                minP = config.minP,
                repetitionPenalty = config.repetitionPenalty,
                systemPrompt = config.systemPrompt,
                thinkingEnabled = config.thinkingEnabled,
                reasoningBudget = config.reasoningBudget.toString(),
                isSystemPreset = config.isSystemPreset,
                defaultAssignments = config.defaultAssignments.map { it.toAssignmentUi() },
            )
    }
