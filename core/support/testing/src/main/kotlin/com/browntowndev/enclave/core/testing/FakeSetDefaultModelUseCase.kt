package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase

/**
 * Recording [SetDefaultModelUseCase] fake (ENC-28; consolidated under ENC-784).
 *
 * [Args]/[calls] record all six slots. [Call]/[recordedCalls] keep the legacy
 * three-field shape (model type + local/api config ids) that the
 * `:core:application` BulkAssign suites still assert on, derived from [calls]
 * so both views always agree.
 */
class FakeSetDefaultModelUseCase : SetDefaultModelUseCase {
    data class Args(
        val modelType: ModelType,
        val localConfigId: LocalModelConfigurationId?,
        val apiConfigId: ApiModelConfigurationId?,
        val ttsProviderId: TtsProviderId?,
        val mediaProviderId: MediaProviderId?,
        val liveVoiceProviderId: LiveVoiceProviderId?,
    )

    data class Call(
        val modelType: ModelType,
        val localConfigId: LocalModelConfigurationId?,
        val apiConfigId: ApiModelConfigurationId?,
    )

    val calls = mutableListOf<Args>()

    /** Legacy three-field projection of [calls], in call order. */
    val recordedCalls: List<Call>
        get() = calls.map { Call(it.modelType, it.localConfigId, it.apiConfigId) }

    var outcomeToReturn: SetDefaultModelOutcome = SetDefaultModelOutcome.Success

    override suspend fun invoke(
        modelType: ModelType,
        localConfigId: LocalModelConfigurationId?,
        apiConfigId: ApiModelConfigurationId?,
        ttsProviderId: TtsProviderId?,
        mediaProviderId: MediaProviderId?,
        liveVoiceProviderId: LiveVoiceProviderId?,
    ): SetDefaultModelOutcome {
        calls += Args(modelType, localConfigId, apiConfigId, ttsProviderId, mediaProviderId, liveVoiceProviderId)
        return outcomeToReturn
    }
}
