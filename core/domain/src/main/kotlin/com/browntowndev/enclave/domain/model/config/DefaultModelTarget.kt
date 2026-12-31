package com.browntowndev.enclave.domain.model.config

/**
 * The single assignment target of a default-model slot (ENC-1152 Chomp fix).
 *
 * Owns the exactly-one-target invariant by construction: a slot is assigned
 * exactly one variant, so invalid combinations (a Provided catalog id beside
 * a config FK, a config id for two slots' kinds, a blank catalog id) are not
 * representable at the port boundary and only fail — if at all — when a
 * legacy nullable-id bag is converted via [resolveDefaultModelTarget].
 * Repository implementations map each variant back onto the same persisted
 * columns (schema v9); the target is an API shape, not a storage shape.
 */
sealed interface DefaultModelTarget {
    /** On-device local model configuration. */
    data class Local(
        val configId: LocalModelConfigurationId,
    ) : DefaultModelTarget

    /** BYOK API model configuration. */
    data class Api(
        val configId: ApiModelConfigurationId,
    ) : DefaultModelTarget

    /** TTS provider. */
    data class Tts(
        val providerId: TtsProviderId,
    ) : DefaultModelTarget

    /** Media generation provider. */
    data class Media(
        val providerId: MediaProviderId,
    ) : DefaultModelTarget

    /** Live Voice provider. */
    data class LiveVoice(
        val providerId: LiveVoiceProviderId,
    ) : DefaultModelTarget

    /** Provided catalog model (remote catalog id, no local parent row). */
    data class Provided(
        val catalogId: String,
    ) : DefaultModelTarget {
        init {
            require(catalogId.isNotBlank()) { "Provided assignments require a non-blank catalog id" }
        }
    }
}

/** Legacy nullable-id bag for [resolveDefaultModelTarget]: one field per target kind, all null by default. */
data class LegacyDefaultModelTargetIds(
    val localConfigId: LocalModelConfigurationId? = null,
    val apiConfigId: ApiModelConfigurationId? = null,
    val ttsProviderId: TtsProviderId? = null,
    val mediaProviderId: MediaProviderId? = null,
    val liveVoiceProviderId: LiveVoiceProviderId? = null,
    val providedModelId: String? = null,
)

/**
 * The one place a legacy nullable-id bag is converted to a [DefaultModelTarget].
 *
 * Callers that still carry nullable ids (slot validation in
 * `SetDefaultModelUseCase`, reassignment in the delete use cases) validate
 * their slot shape first, then resolve here so the exactly-one-target rule
 * lives in exactly one function. Throws [IllegalArgumentException] when the
 * bag does not name exactly one target, mirroring the entity invariant.
 */
fun resolveDefaultModelTarget(ids: LegacyDefaultModelTargetIds): DefaultModelTarget {
    val targets =
        listOfNotNull(
            ids.localConfigId?.let { DefaultModelTarget.Local(it) },
            ids.apiConfigId?.let { DefaultModelTarget.Api(it) },
            ids.ttsProviderId?.let { DefaultModelTarget.Tts(it) },
            ids.mediaProviderId?.let { DefaultModelTarget.Media(it) },
            ids.liveVoiceProviderId?.let { DefaultModelTarget.LiveVoice(it) },
            ids.providedModelId?.let { DefaultModelTarget.Provided(it) },
        )
    require(targets.size == 1) {
        "Exactly one default-model target must be non-null (was ${targets.size})"
    }
    return targets.single()
}

/**
 * First non-blank candidate, in order — the single precedence rule for the
 * effective model id (API catalog id, else Provided catalog id). Shared by
 * [DefaultModelAssignment.effectiveModelId] and the repository's entity/view
 * mapping paths so the fallback cannot drift between them (ENC-1152).
 */
fun firstNonBlankModelId(vararg candidates: String?): String? = candidates.firstOrNull { !it.isNullOrBlank() }
