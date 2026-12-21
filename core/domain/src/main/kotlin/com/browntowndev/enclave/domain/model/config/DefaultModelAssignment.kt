package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Represents which model (on-device or API) is assigned to a given ModelType slot.
 *
 * Contract tightening (ENC-1148): [source]/[providedModelId] stay as fields
 * because stacked persistence (ENC-1152) stores exactly those columns, but
 * invalid combinations are no longer representable: a [ModelSource.PROVIDED]
 * assignment requires a non-blank [providedModelId], and a non-PROVIDED
 * (or legacy null-source) assignment forbids one. A fuller sealed contract
 * would break the stacked schema, so the invariants live here instead.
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
    /** Catalog model id for [ModelSource.PROVIDED] assignments; required there, forbidden elsewhere. */
    val providedModelId: String? = null,
) {
    init {
        if (source == ModelSource.PROVIDED) {
            require(!providedModelId.isNullOrBlank()) {
                "PROVIDED assignments require a non-blank providedModelId"
            }
        } else {
            require(providedModelId == null) {
                "providedModelId is only valid for PROVIDED assignments"
            }
        }
    }
}
