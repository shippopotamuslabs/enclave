package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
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
                draft.toApiModelConfiguration(
                    apiCredentialsId = draft.credentialsId.takeIf { it.value.isNotEmpty() } ?: parentCredentialsId,
                    provider = provider,
                    defaultReasoningEffort = defaultReasoningEffort,
                    routingPolicy = ApiPresetRoutingPolicy.GATE_AND_PIN,
                ),
            )
    }
