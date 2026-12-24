package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ApiModelPort

internal class SetDefaultApiTargetValidator(
    private val apiModelRepository: ApiModelPort,
) {
    internal suspend fun apiTargetOutcome(
        modelType: ModelType,
        apiConfigId: ApiModelConfigurationId,
    ): SetDefaultModelOutcome =
        when (modelType) {
            // ENC-654: DEFAULT is the everyday chat slot; MAIN keeps its
            // separate Council synthesis role and stays chat-validated.
            ModelType.MAIN, ModelType.DEFAULT -> chatSlotOutcome(apiConfigId)
            ModelType.FAST, ModelType.THINKING ->
                SetDefaultModelOutcome.InvalidAssignment(
                    "Fast and Thinking slots are deprecated; assign to the Default slot.",
                )
            ModelType.VISION -> visionApiConfigOutcome(apiConfigId)
            ModelType.TTS -> SetDefaultModelOutcome.InvalidAssignment("TTS slot is TTS-only.")
            ModelType.LIVE_VOICE ->
                SetDefaultModelOutcome.InvalidAssignment("Live Voice slot is LIVE_VOICE-only.")
            ModelType.IMAGE_GENERATION ->
                SetDefaultModelOutcome.InvalidAssignment(
                    "Image generation slot accepts a local model or a media provider.",
                )
            ModelType.IMAGE_EDIT ->
                SetDefaultModelOutcome.InvalidAssignment(
                    "Image edit slot accepts a local model or a media provider.",
                )
            ModelType.VIDEO_GENERATION, ModelType.MUSIC_GENERATION ->
                SetDefaultModelOutcome.InvalidAssignment("Media generation slots are Media-only.")
            else -> SetDefaultModelOutcome.Success
        }

    internal suspend fun chatSlotOutcome(apiConfigId: ApiModelConfigurationId): SetDefaultModelOutcome {
        val config =
            apiModelRepository.getConfigurationById(apiConfigId)
                ?: return SetDefaultModelOutcome.MissingApiConfiguration(
                    "Chat slot requires a valid API model configuration.",
                )
        val credentials =
            apiModelRepository.getCredentialsById(config.apiCredentialsId)
                ?: return SetDefaultModelOutcome.MissingApiCredentials(
                    "Chat slot requires valid API credentials.",
                )
        return if (credentials.provider.supportsChat) {
            SetDefaultModelOutcome.Success
        } else {
            SetDefaultModelOutcome.UnsupportedProvider("'${credentials.provider.name}' does not support chat.")
        }
    }

    internal suspend fun visionApiConfigOutcome(apiConfigId: ApiModelConfigurationId): SetDefaultModelOutcome {
        val config =
            apiModelRepository.getConfigurationById(apiConfigId)
                ?: return SetDefaultModelOutcome.MissingApiConfiguration(
                    "Vision slot requires a valid API model configuration.",
                )
        val credentials =
            apiModelRepository.getCredentialsById(config.apiCredentialsId)
                ?: return SetDefaultModelOutcome.MissingApiCredentials(
                    "Vision slot requires valid API credentials.",
                )
        return when {
            !credentials.provider.supportsChat ->
                SetDefaultModelOutcome.UnsupportedProvider("'${credentials.provider.name}' does not support vision.")
            !config.isMultimodal ->
                SetDefaultModelOutcome.UnsupportedProvider("Vision slot requires a multimodal API model.")
            else -> SetDefaultModelOutcome.Success
        }
    }
}
