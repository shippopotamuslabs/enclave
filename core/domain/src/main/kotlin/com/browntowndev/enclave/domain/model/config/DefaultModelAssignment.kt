package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Represents which model (on-device or API) is assigned to a given ModelType slot.
 */
data class DefaultModelAssignment(
    val modelType: ModelType,
    val localConfigId: LocalModelConfigurationId? = null,
    val apiConfigId: ApiModelConfigurationId? = null,
    val ttsProviderId: TtsProviderId? = null,
    val mediaProviderId: MediaProviderId? = null,
    val liveVoiceProviderId: LiveVoiceProviderId? = null,
    // Resolved display data for the UI
    val displayName: String? = null,
    val presetName: String? = null,
    val providerName: String? = null,
    /** API preset model id (provider catalog id), e.g. grok-4-3. */
    val modelId: String? = null,
    /**
     * Routing source when known (ENC-1148). Null for assignments resolved
     * from storage before Provided persistence existed; the factory treats
     * null as the legacy local/API resolution. [ModelSource.PROVIDED]
     * assignments carry no local/api config ids.
     */
    val source: ModelSource? = null,
    /** Catalog model id for [ModelSource.PROVIDED] assignments; falls back to [modelId]. */
    val providedModelId: String? = null,
)
