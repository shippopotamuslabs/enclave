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
 * (or legacy null-source) assignment forbids one. The sealed write boundary
 * is [DefaultModelTarget] (see [fromTarget]); the fields here stay because
 * persistence (ENC-1152, schema v9) stores exactly those columns, and
 * [target]/[effectiveModelId] are the derived single-read paths over them.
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

    /**
     * The sealed target this assignment resolves to, or null when no target
     * id is set (display-only rows in tests/previews). Derived from the
     * stored fields so read paths share the write boundary's shape.
     */
    val target: DefaultModelTarget?
        get() =
            when {
                // ENC-1311: the synthetic Provided TTS assignment is stored
                // through the PROVIDED encoding; its target is the TTS
                // target, not a Provided catalog target.
                ProvidedTtsAsset.isProvidedTts(ttsProviderId) ->
                    ttsProviderId?.let { DefaultModelTarget.Tts(it) }
                source == ModelSource.PROVIDED -> providedModelId?.let { DefaultModelTarget.Provided(it) }
                localConfigId != null -> DefaultModelTarget.Local(localConfigId)
                apiConfigId != null -> DefaultModelTarget.Api(apiConfigId)
                ttsProviderId != null -> DefaultModelTarget.Tts(ttsProviderId)
                mediaProviderId != null -> DefaultModelTarget.Media(mediaProviderId)
                liveVoiceProviderId != null -> DefaultModelTarget.LiveVoice(liveVoiceProviderId)
                else -> null
            }

    /**
     * Effective catalog model id: API preset [modelId] when non-blank, else
     * the Provided [providedModelId]. The one precedence rule — see
     * [firstNonBlankModelId], which the repository mapping paths also use.
     */
    val effectiveModelId: String? get() = firstNonBlankModelId(modelId, providedModelId)

    companion object {
        /** Builds an assignment from a sealed [target]; the inverse of [target]. */
        fun fromTarget(
            modelType: ModelType,
            target: DefaultModelTarget,
        ): DefaultModelAssignment =
            when (target) {
                is DefaultModelTarget.Local -> DefaultModelAssignment(modelType = modelType, localConfigId = target.configId)
                is DefaultModelTarget.Api -> DefaultModelAssignment(modelType = modelType, apiConfigId = target.configId)
                is DefaultModelTarget.Tts -> DefaultModelAssignment(modelType = modelType, ttsProviderId = target.providerId)
                is DefaultModelTarget.Media -> DefaultModelAssignment(modelType = modelType, mediaProviderId = target.providerId)
                is DefaultModelTarget.LiveVoice ->
                    DefaultModelAssignment(modelType = modelType, liveVoiceProviderId = target.providerId)
                is DefaultModelTarget.Provided ->
                    DefaultModelAssignment(
                        modelType = modelType,
                        source = ModelSource.PROVIDED,
                        providedModelId = target.catalogId,
                    )
            }
    }
}
