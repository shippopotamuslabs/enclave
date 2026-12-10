package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.enforcePinningInvariant
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import javax.inject.Inject

open class SaveApiPresetUseCase
    @Inject
    constructor(
        private val saveApiModelConfigurationUseCase: SaveApiModelConfigurationUseCase,
    ) {
        open suspend operator fun invoke(
            provider: ApiProvider,
            parentCredentialsId: ApiCredentialsId,
            defaultReasoningEffort: ApiReasoningEffort?,
            draft: ApiPresetDraft,
        ): Result<ApiModelConfigurationId> =
            saveApiModelConfigurationUseCase(
                ApiModelConfiguration(
                    id = draft.id,
                    apiCredentialsId = draft.credentialsId.takeIf { it.value.isNotEmpty() } ?: parentCredentialsId,
                    modelId = draft.modelId,
                    isMultimodal = draft.isMultimodal,
                    displayName = draft.displayName,
                    maxTokens = draft.maxTokens.toIntOrNull() ?: 4096,
                    contextWindow = draft.contextWindow.toIntOrNull() ?: 4096,
                    temperature = draft.temperature,
                    topP = draft.topP,
                    topK = draft.topK.toIntOrNull() ?: 40,
                    minP = draft.minP,
                    frequencyPenalty = draft.frequencyPenalty,
                    presencePenalty = draft.presencePenalty,
                    maxTokensDisabled = draft.maxTokensDisabled,
                    temperatureDisabled = draft.temperatureDisabled,
                    topPDisabled = draft.topPDisabled,
                    topKDisabled = draft.topKDisabled,
                    minPDisabled = draft.minPDisabled,
                    frequencyPenaltyDisabled = draft.frequencyPenaltyDisabled,
                    presencePenaltyDisabled = draft.presencePenaltyDisabled,
                    systemPrompt = draft.systemPrompt,
                    reasoningEffort = draft.reasoningEffort ?: defaultReasoningEffort,
                    customHeaders =
                        draft.customHeaders
                            .filter { (key, value) -> key.isNotBlank() && value.isNotBlank() }
                            .associate { (key, value) -> key to value },
                    openRouterRouting =
                        if (provider == ApiProvider.OPENROUTER) {
                            draft.openRouterRouting.enforcePinningInvariant()
                        } else {
                            OpenRouterRoutingConfiguration()
                        },
                    pricing = draft.pricing,
                    includeReasoningContentOnRequest = draft.includeReasoningContentOnRequest,
                ),
            )
    }
