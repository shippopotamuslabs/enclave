package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.modelconfig.GetActiveModelConfigurationUseCase
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ChatModeUi
import javax.inject.Inject

data class PhotoAttachmentPolicy(
    val isEnabled: Boolean,
    val maxItems: Int = 1,
    val disabledReason: String? = null,
)

class PhotoAttachmentPolicyResolver
    @Inject
    constructor(
        private val getActiveModelConfigurationUseCase: GetActiveModelConfigurationUseCase,
    ) {
        suspend fun resolve(
            selectedMode: ChatModeUi,
            modelOverride: ChatModelOverride? = null,
        ): PhotoAttachmentPolicy {
            val activeConfig = activeConfigFor(selectedMode, modelOverride)
            val visionConfig = getActiveModelConfigurationUseCase.getActiveConfiguration(ModelType.VISION)
            val apiVisionConfigured = visionConfig?.let { it.isLocal == false && it.isMultimodal } ?: false
            val activeVisionCapable = activeConfig?.isMultimodal == true
            val maxItems = maxItemsFor(activeConfig, visionConfig, apiVisionConfigured)
            return policyFor(
                selectedMode = selectedMode,
                maxItems = maxItems,
                activeVisionCapable = activeVisionCapable,
                apiVisionConfigured = apiVisionConfigured,
            )
        }

        private suspend fun activeConfigFor(
            selectedMode: ChatModeUi,
            modelOverride: ChatModelOverride?,
        ): ActiveModelConfiguration? =
            when (selectedMode) {
                ChatModeUi.FAST -> getActiveModelConfigurationUseCase.getActiveConfiguration(ModelType.FAST)
                ChatModeUi.THINKING -> getActiveModelConfigurationUseCase.getActiveConfiguration(ModelType.THINKING)
                ChatModeUi.COUNCIL -> null
                ChatModeUi.OTHER ->
                    modelOverride?.let { getActiveModelConfigurationUseCase.getActiveConfigurationByOverride(it) }
            }

        private fun maxItemsFor(
            activeConfig: ActiveModelConfiguration?,
            visionConfig: ActiveModelConfiguration?,
            apiVisionConfigured: Boolean,
        ): Int =
            when {
                activeConfig?.isMultimodal == true -> activeConfigMaxItems(activeConfig)
                apiVisionConfigured -> visionConfigMaxItems(visionConfig)
                else -> 0
            }

        private fun activeConfigMaxItems(activeConfig: ActiveModelConfiguration): Int =
            when {
                activeConfig.isLocal -> 1
                activeConfig.apiProvider == ApiProvider.GOOGLE -> GOOGLE_VISION_MAX_IMAGES
                else -> DEFAULT_API_VISION_MAX_IMAGES
            }

        private fun visionConfigMaxItems(visionConfig: ActiveModelConfiguration?): Int =
            if (visionConfig?.apiProvider == ApiProvider.GOOGLE) {
                GOOGLE_VISION_MAX_IMAGES
            } else {
                DEFAULT_API_VISION_MAX_IMAGES
            }

        private fun policyFor(
            selectedMode: ChatModeUi,
            maxItems: Int,
            activeVisionCapable: Boolean,
            apiVisionConfigured: Boolean,
        ): PhotoAttachmentPolicy =
            when (selectedMode) {
                ChatModeUi.FAST, ChatModeUi.THINKING ->
                    if (activeVisionCapable || apiVisionConfigured) {
                        enabledPolicy(maxItems)
                    } else {
                        disabledPolicy(
                            "Photo attachments require a vision-capable Fast/Thinking model " +
                                "or a configured API vision model.",
                        )
                    }
                ChatModeUi.COUNCIL ->
                    if (apiVisionConfigured) {
                        enabledPolicy(maxItems)
                    } else {
                        disabledPolicy(
                            "Council mode requires a configured API vision model for photo attachments.",
                        )
                    }
                ChatModeUi.OTHER ->
                    if (activeVisionCapable || apiVisionConfigured) {
                        enabledPolicy(maxItems)
                    } else {
                        disabledPolicy(
                            "Photo attachments require a vision-capable override model " +
                                "or a configured API vision model.",
                        )
                    }
            }

        private fun enabledPolicy(maxItems: Int) = PhotoAttachmentPolicy(isEnabled = true, maxItems = maxItems)

        private fun disabledPolicy(reason: String) =
            PhotoAttachmentPolicy(isEnabled = false, maxItems = 0, disabledReason = reason)

        private companion object {
            private const val GOOGLE_VISION_MAX_IMAGES = 3600
            private const val DEFAULT_API_VISION_MAX_IMAGES = 20
        }
    }
