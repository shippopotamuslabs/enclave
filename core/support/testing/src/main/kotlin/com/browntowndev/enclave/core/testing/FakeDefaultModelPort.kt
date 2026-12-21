package com.browntowndev.enclave.core.testing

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
import kotlinx.coroutines.flow.update

/** In-memory [DefaultModelPort] fake (ENC-28). */
class FakeDefaultModelPort : DefaultModelPort {
    private val defaultsFlow = MutableStateFlow<List<DefaultModelAssignment>>(emptyList())

    /** Replaces all defaults at once (drives observeDefaults emissions). */
    fun emitDefaults(assignments: List<DefaultModelAssignment>) {
        defaultsFlow.value = assignments
    }

    fun seed(assignment: DefaultModelAssignment) {
        defaultsFlow.update { current -> current.filterNot { it.modelType == assignment.modelType } + assignment }
    }

    /** Every [ModelType] passed to [getDefault], in call order (ENC-28). */
    val getDefaultCalls = mutableListOf<ModelType>()

    override suspend fun getDefault(modelType: ModelType): DefaultModelAssignment? {
        getDefaultCalls += modelType
        return defaultsFlow.value.firstOrNull { it.modelType == modelType }
    }

    override fun observeDefaults(): Flow<List<DefaultModelAssignment>> = defaultsFlow.asStateFlow()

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
        seed(
            DefaultModelAssignment(
                modelType = modelType,
                localConfigId = localConfigId,
                apiConfigId = apiConfigId,
                ttsProviderId = ttsProviderId,
                mediaProviderId = mediaProviderId,
                liveVoiceProviderId = liveVoiceProviderId,
                source = source,
                providedModelId = providedModelId,
            ),
        )
    }

    override suspend fun clearDefault(modelType: ModelType) {
        defaultsFlow.update { current -> current.filterNot { it.modelType == modelType } }
    }
}
