package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import java.util.UUID

/**
 * Shared projection of a provider asset draft for feature-layer coordinators;
 * [assetId] projects the stored string [id] to its typed domain id.
 */
interface ProviderAssetUi<ID> {
    val id: String
    val assetId: ID
    val provider: ApiProviderUi
    val baseUrl: String?
    val credentialAlias: String
    val useAsDefault: Boolean
    val modelName: String?
}

/**
 * Presentation-owned assignment-selection models (ENC-524): plain
 * strings and mirror enums only \u2014 no domain types are stored. Feature-layer
 * mappers convert domain models into these at the ViewModel boundary.
 */
@Immutable
data class TtsProviderAssetUi(
    override val id: String = "",
    val displayName: String = "",
    override val provider: ApiProviderUi = ApiProviderUi.OPENAI,
    val voiceName: String = "",
    override val modelName: String? = null,
    override val baseUrl: String? = null,
    override val credentialAlias: String = "",
    override val useAsDefault: Boolean = false,
) : ProviderAssetUi<TtsProviderId> {
    override val assetId: TtsProviderId get() = TtsProviderId(id)
}

@Immutable
data class LiveVoiceProviderAssetUi(
    override val id: String = "",
    val displayName: String = "",
    override val provider: ApiProviderUi = ApiProviderUi.OPENAI,
    val voiceName: String = "",
    override val modelName: String? = null,
    override val baseUrl: String? = null,
    override val credentialAlias: String = "",
    override val useAsDefault: Boolean = false,
) : ProviderAssetUi<LiveVoiceProviderId> {
    override val assetId: LiveVoiceProviderId get() = LiveVoiceProviderId(id)
}

@Immutable
data class MediaProviderAssetUi(
    override val id: String = "",
    val displayName: String = "",
    override val provider: ApiProviderUi = ApiProviderUi.OPENAI,
    val capability: MediaCapabilityUi = MediaCapabilityUi.IMAGE,
    val tasks: Set<MediaTaskUi> = emptySet(),
    override val modelName: String = "",
    override val baseUrl: String? = null,
    override val credentialAlias: String = "",
    override val useAsDefault: Boolean = false,
) : ProviderAssetUi<MediaProviderId> {
    override val assetId: MediaProviderId get() = MediaProviderId(id)
}

/**
 * Presentation form of a stored API-model asset.
 *
 * Invariant (ENC-788): [baseUrl] is already migrated for providers with a
 * closed set of supported endpoints (Z.ai, DeepSeek) — legacy stored URLs
 * never reach this type. Stored assets must therefore be produced by
 * `ApiModelAssetUiMapper`, which applies `StoredProviderBaseUrlMigration`;
 * direct constructions are reserved for fresh drafts whose [baseUrl] is a
 * provider default or a supported preset URL.
 */
@Immutable
data class ApiModelAssetUi(
    val credentialsId: String,
    val displayName: String,
    override val provider: ApiProviderUi,
    override val baseUrl: String?,
    override val credentialAlias: String,
    val configurations: List<ApiModelConfigUi>,
) : ProviderAssetUi<ApiCredentialsId> {
    // BYOK assets carry neither a coordinator-level default (assignment is
    // preset-level, handled outside the provider-asset lifecycle) nor an
    // asset-level model (the preset draft carries it); the constant
    // projections keep shared lifecycle helpers away from those paths.
    override val id: String get() = credentialsId
    override val assetId: ApiCredentialsId get() = ApiCredentialsId(credentialsId)
    override val useAsDefault: Boolean get() = false
    override val modelName: String? get() = null

    init {
        // Enforcement of the invariant above (ENC-788): construction or copy
        // with an unmigrated closed-set URL fails fast instead of silently
        // displaying one URL while saving another.
        require(baseUrl == migratedBaseUrlFor(provider, baseUrl)) {
            "ApiModelAssetUi baseUrl must already be migrated for closed-set providers; " +
                "build stored assets via ApiModelAssetUiMapper"
        }
    }
}

@Immutable
data class ReusableApiCredentialUi(
    val credentialsId: String,
    val displayName: String,
    val providerLabel: String,
    val credentialAlias: String,
)

/**
 * [id] is the stable row identity for the custom-headers editor's lazy list:
 * assigned on creation, preserved by `copy()` on edit, and dropped at the
 * domain boundary (domain headers are a name/value map with no identity).
 */
@Immutable
data class CustomHeaderUi(
    val key: String = "",
    val value: String = "",
    val id: String = UUID.randomUUID().toString(),
)

@Immutable
data class ApiModelConfigUi(
    val id: String = "",
    val credentialsId: String = "",
    val modelId: String = "",
    val isMultimodal: Boolean = false,
    val displayName: String = "",
    val maxTokens: String = "4096",
    val contextWindow: String = "4096",
    val temperature: Double = 0.7,
    val topP: Double = 0.95,
    val topK: String = "40",
    val minP: Double = 0.05,
    val frequencyPenalty: Double = 0.0,
    val presencePenalty: Double = 0.0,
    val maxTokensDisabled: Boolean = false,
    val temperatureDisabled: Boolean = false,
    val topPDisabled: Boolean = false,
    val topKDisabled: Boolean = false,
    val minPDisabled: Boolean = false,
    val frequencyPenaltyDisabled: Boolean = false,
    val presencePenaltyDisabled: Boolean = false,
    val customHeaders: List<CustomHeaderUi> = emptyList(),
    val openRouterRouting: OpenRouterRoutingConfigurationUi = OpenRouterRoutingConfigurationUi(),
    val thinkingEnabled: Boolean = false,
    val systemPrompt: String = "",
    val reasoningEffort: ApiReasoningEffortUi? = null,
    val includeReasoningContentOnRequest: Boolean = false,
    val promptPriceUsdPerMillion: String = "",
    val completionPriceUsdPerMillion: String = "",
    val cachedPromptPriceUsdPerMillion: String = "",
    val isFreshPreset: Boolean = false,
)

@Immutable
data class LocalModelAssetUi(
    val metadataId: String,
    val huggingFaceModelName: String,
    val friendlyName: String,
    val providerName: String,
    val format: String,
    val remoteFileName: String,
    val sizeInBytes: Long,
    val configurations: List<LocalModelConfigUi>,
    val isExpanded: Boolean = false,
    val isMultimodal: Boolean = false,
    val isImageGenerationCapable: Boolean = false,
    val imageGenerationPackId: String? = null,
    val isSoftDeleted: Boolean = false,
    /** Files dual-checked on disk (ENC-911); false renders Not downloaded + download action. */
    val isFilesPresent: Boolean = true,
    val hasFailedDownload: Boolean = false,
) {
    /** Single encoding of download-only rows: soft-deleted or files absent (ENC-911). */
    val isDownloadOnly: Boolean
        get() = isSoftDeleted || !isFilesPresent
}

@Immutable
data class LocalModelConfigUi(
    val id: String = "",
    val localModelId: String = "",
    val displayName: String = "",
    val maxTokens: String = "4096",
    val contextWindow: String = "4096",
    val temperature: Double = 0.7,
    val topP: Double = 0.95,
    val topK: String = "40",
    val minP: Double = 0.0,
    val repetitionPenalty: Double = 1.1,
    val systemPrompt: String = "",
    val thinkingEnabled: Boolean = false,
    val reasoningBudget: String = "1024",
    val isSystemPreset: Boolean = false,
    val defaultAssignments: List<AssignmentModelTypeUi> = emptyList(),
) {
    companion object {
        /** Presentation-owned entry point for the domain reasoning-budget policy (ENC-781). */
        fun defaultReasoningBudget(contextWindow: Int): Int =
            com.browntowndev.enclave.domain.model.config.LocalModelConfiguration.defaultReasoningBudget(contextWindow)
    }
}

/** Mirror of the domain API-provider enum for assignment UI (ENC-524). */
enum class ApiProviderUi(
    val displayName: String,
) {
    ANTHROPIC("Anthropic"),
    OPENAI("OpenAI"),
    OPENROUTER("OpenRouter"),
    XAI("xAI"),
    GOOGLE("Google"),
    FAL("fal.ai"),
    ZAI("Z.ai"),
    DEEPSEEK("DeepSeek"),
    ;

    // Policy values derive from the domain provider (single source of truth);
    // see ApiProviderUiPolicyParityTest.
    val supportsChat: Boolean
        get() = toDomain().supportsChat

    val exposesDiscoveryModelPricing: Boolean
        get() = toDomain().exposesDiscoveryModelPricing

    val defaultBaseUrl: String?
        get() = toDomain().defaultBaseUrl()

    val defaultPresetTemperature: Double
        get() = toDomain().defaultPresetTemperature()

    val supportsRealtimeVoice: Boolean
        get() = toDomain().supportsRealtimeVoice

    /** Live Voice default model ID for this provider, or null when it has none (ENC-788). */
    val liveVoiceDefaultModelId: String?
        get() =
            com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy
                .defaultModelId(toDomain())

    /** Live Voice voices for this provider; the mapped list is built once per provider (ENC-788). */
    val liveVoiceVoices: List<LiveVoiceVoiceUi>
        get() = liveVoiceVoicesByProvider.getValue(this)

    val supportsLiveVoiceCustomBaseUrl: Boolean
        get() =
            com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy
                .supportsCustomBaseUrl(toDomain())

    /** TTS default model ID for this provider, or null when it has none (ENC-788). */
    val ttsDefaultModelId: String?
        get() =
            com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy
                .defaultModelId(toDomain())

    /** Whether this provider shows model discovery in the TTS form (ENC-788). */
    val supportsTtsModelDiscovery: Boolean
        get() =
            com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy
                .supportsModelDiscovery(toDomain())

    /** Whether this provider shows the optional base-URL field in the TTS form (ENC-788). */
    val supportsTtsCustomBaseUrl: Boolean
        get() =
            com.browntowndev.enclave.domain.model.inference.TtsProviderPolicy
                .supportsCustomBaseUrl(toDomain())

    companion object {
        const val GENERIC_PRESET_TEMPERATURE: Double =
            com.browntowndev.enclave.domain.model.inference.ApiProvider.GENERIC_PRESET_TEMPERATURE

        // Lazy: built on first access, after every enum entry exists.
        private val liveVoiceVoicesByProvider: Map<ApiProviderUi, List<LiveVoiceVoiceUi>> by
            lazy {
                entries.associateWith { ui ->
                    com.browntowndev.enclave.domain.model.inference.LiveVoiceProviderPolicy
                        .voicesForProvider(ui.toDomain())
                        .map { voice -> LiveVoiceVoiceUi(id = voice.id, displayName = voice.displayName) }
                }
            }
    }
}

/** Presentation mirror of a Live Voice voice option (ENC-788). */
@Immutable
data class LiveVoiceVoiceUi(
    val id: String,
    val displayName: String,
)

/** Mirror of the domain media-capability enum for assignment UI (ENC-524). */
enum class MediaCapabilityUi {
    IMAGE,
    VIDEO,
    MUSIC,
}

/** Mirror of the domain media-task enum for assignment UI (ENC-524). */
enum class MediaTaskUi {
    TEXT_TO_IMAGE,
    EDIT_IMAGE,
    TEXT_TO_VIDEO,
    IMAGE_TO_VIDEO,
}

/** Mirror of the domain reasoning-effort enum for assignment UI (ENC-524). */
enum class ApiReasoningEffortUi(
    val displayName: String,
) {
    NONE("None"),
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
    XHIGH("X-High"),
}

/** Mirror of the domain model-type enum for assignment UI (ENC-524); names match the domain enum. */
enum class AssignmentModelTypeUi {
    VISION,
    DRAFT_ONE,
    DRAFT_TWO,
    MAIN,
    FAST,
    THINKING,
    FINAL_SYNTHESIS,
    TTS,
    LIVE_VOICE,
    IMAGE_GENERATION,
    IMAGE_EDIT,
    VIDEO_GENERATION,
    IMAGE_TO_VIDEO,
    MUSIC_GENERATION,
    UNASSIGNED,
}

/** Mirror of the domain OpenRouter provider-sort enum for assignment UI (ENC-524). */
enum class OpenRouterProviderSortUi(
    val displayName: String,
) {
    PRICE("Price"),
    LATENCY("Latency"),
    THROUGHPUT("Throughput"),
}

/** Mirror of the domain OpenRouter data-collection policy for assignment UI (ENC-524). */
enum class OpenRouterDataCollectionPolicyUi(
    val displayName: String,
) {
    ALLOW("Allow"),
    DENY("Deny"),
}

@Immutable
data class OpenRouterRoutingConfigurationUi(
    val providerSort: OpenRouterProviderSortUi = OpenRouterProviderSortUi.THROUGHPUT,
    val allowFallbacks: Boolean = true,
    val requireParameters: Boolean = false,
    val dataCollectionPolicy: OpenRouterDataCollectionPolicyUi = OpenRouterDataCollectionPolicyUi.DENY,
    val zeroDataRetention: Boolean = false,
    val preferredProvider: String? = null,
)
