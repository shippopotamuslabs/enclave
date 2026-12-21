package com.browntowndev.enclave.application.usecase

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

class FakeDefaultModelPort : DefaultModelPort {
    private val _defaults = MutableStateFlow<Map<ModelType, DefaultModelAssignment>>(emptyMap())

    override suspend fun getDefault(modelType: ModelType): DefaultModelAssignment? = _defaults.value[modelType]

    override fun observeDefaults(): Flow<List<DefaultModelAssignment>> = _defaults.asStateFlow().map { it.values.toList() }

    override suspend fun setDefault(
        modelType: ModelType,
        localConfigId: LocalModelConfigurationId?,
        apiConfigId: ApiModelConfigurationId?,
        ttsProviderId: TtsProviderId?,
        mediaProviderId: MediaProviderId?,
        liveVoiceProviderId: LiveVoiceProviderId?,
        source: ModelSource?,
        providedModelId: String?,
    ) {
        val current = _defaults.value.toMutableMap()
        current[modelType] =
            DefaultModelAssignment(
                modelType = modelType,
                localConfigId = localConfigId,
                apiConfigId = apiConfigId,
                ttsProviderId = ttsProviderId,
                mediaProviderId = mediaProviderId,
                liveVoiceProviderId = liveVoiceProviderId,
                source = source,
                providedModelId = providedModelId,
            )
        _defaults.value = current
    }

    override suspend fun clearDefault(modelType: ModelType) {
        val current = _defaults.value.toMutableMap()
        current.remove(modelType)
        _defaults.value = current
    }

    fun seed(defaults: List<DefaultModelAssignment>) {
        _defaults.value = defaults.associateBy { it.modelType }
    }
}
