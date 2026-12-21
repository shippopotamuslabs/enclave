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
 * [Args]/[calls] record all seven slots in call order.
 */
class FakeSetDefaultModelUseCase : SetDefaultModelUseCase {
    data class Args(
        val modelType: ModelType,
        val localConfigId: LocalModelConfigurationId?,
        val apiConfigId: ApiModelConfigurationId?,
        val ttsProviderId: TtsProviderId?,
        val mediaProviderId: MediaProviderId?,
        val liveVoiceProviderId: LiveVoiceProviderId?,
        val providedModelId: String? = null,
    )

    val calls = mutableListOf<Args>()

    var outcomeToReturn: SetDefaultModelOutcome = SetDefaultModelOutcome.Success

    override suspend fun invoke(
        modelType: ModelType,
        localConfigId: LocalModelConfigurationId?,
        apiConfigId: ApiModelConfigurationId?,
        ttsProviderId: TtsProviderId?,
        mediaProviderId: MediaProviderId?,
        liveVoiceProviderId: LiveVoiceProviderId?,
        providedModelId: String?,
    ): SetDefaultModelOutcome {
        calls += Args(modelType, localConfigId, apiConfigId, ttsProviderId, mediaProviderId, liveVoiceProviderId, providedModelId)
        return outcomeToReturn
    }
}
