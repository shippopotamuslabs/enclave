package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.settings.ApiPresetRoutingPolicy
import com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration
import com.browntowndev.enclave.core.ui.component.byok.ApiModelParameterSupportUi
import com.browntowndev.enclave.core.ui.component.byok.ApiReasoningControlStyleUi
import com.browntowndev.enclave.core.ui.component.byok.ApiReasoningPolicyUi
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterModelEndpointUi
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaultProxyEligible
import com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport
import com.browntowndev.enclave.domain.model.inference.ApiReasoningControlStyle
import com.browntowndev.enclave.domain.model.inference.ApiReasoningPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.StoredProviderBaseUrlMigration
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import com.browntowndev.enclave.domain.model.media.LocalStableDiffusionModelPolicy
import javax.inject.Inject

private object LocalModelAssetConstants {
    val dashGgufRegex = Regex("-GGUF$", RegexOption.IGNORE_CASE)
    val dotGgufRegex = Regex("\\.gguf$", RegexOption.IGNORE_CASE)
    val dotLitertlmRegex = Regex("\\.litertlm$", RegexOption.IGNORE_CASE)
    val dotBinRegex = Regex("\\.bin$", RegexOption.IGNORE_CASE)
    val dotOnnxRegex = Regex("\\.onnx$", RegexOption.IGNORE_CASE)
    val dotTxtRegex = Regex("\\.txt$", RegexOption.IGNORE_CASE)
}

/**
 * The presentation-side entry to the domain stored-URL migration policy
 * (ENC-788): returns [baseUrl] unchanged unless [provider] is a closed-set
 * provider whose stored URL needs migration.
 */
internal fun migratedBaseUrlFor(
    provider: ApiProviderUi,
    baseUrl: String?,
): String? = StoredProviderBaseUrlMigration.migrate(provider.toDomain(), baseUrl)

class ApiModelAssetUiMapper
    @Inject
    constructor() {
        fun map(asset: ApiModelAsset): ApiModelAssetUi =
            ApiModelAssetUi(
                credentialsId = asset.credentials.id.value,
                displayName = asset.credentials.displayName,
                provider = asset.credentials.provider.toAssignmentUi(),
                // Stored-URL migration lives here, in the mapping layer (ENC-788):
                // legacy provider URLs are migrated before any composable sees
                // them, and the provider default applies only when no stored
                // URL survives migration.
                baseUrl =
                    StoredProviderBaseUrlMigration.migrate(
                        provider = asset.credentials.provider,
                        baseUrl = asset.credentials.baseUrl,
                    ) ?: asset.credentials.provider.defaultBaseUrl(),
                credentialAlias = asset.credentials.credentialAlias,
                configurations = asset.configurations.map(::mapConfig),
                byokVaultCredentialId =
                    asset.credentials.byokVaultCredentialId.takeIf { asset.credentials.isByokVaultProxyEligible },
            )

        fun mapReusable(asset: ApiModelAsset): ReusableApiCredentialUi =
            ReusableApiCredentialUi(
                credentialsId = asset.credentials.id.value,
                displayName = asset.credentials.displayName,
                providerLabel = asset.credentials.provider.displayName,
                credentialAlias = asset.credentials.credentialAlias,
            )

        fun mapConfig(config: ApiModelConfiguration): ApiModelConfigUi =
            ApiModelConfigUi(
                id = config.id.value,
                credentialsId = config.apiCredentialsId.value,
                modelId = config.modelId,
                isMultimodal = config.isMultimodal,
                displayName = config.displayName,
                maxTokens = config.maxTokens.toString(),
                contextWindow = config.contextWindow.toString(),
                temperature = config.temperature,
                topP = config.topP,
                topK = config.topK?.toString() ?: "40",
                minP = config.minP,
                frequencyPenalty = config.frequencyPenalty,
                presencePenalty = config.presencePenalty,
                maxTokensDisabled = config.maxTokensDisabled,
                temperatureDisabled = config.temperatureDisabled,
                topPDisabled = config.topPDisabled,
                topKDisabled = config.topKDisabled,
                minPDisabled = config.minPDisabled,
                frequencyPenaltyDisabled = config.frequencyPenaltyDisabled,
                presencePenaltyDisabled = config.presencePenaltyDisabled,
                customHeaders = config.customHeaders.map { CustomHeaderUi(it.key, it.value) },
                openRouterRouting = config.openRouterRouting.toAssignmentUi(),
                thinkingEnabled = false,
                systemPrompt = config.systemPrompt,
                reasoningEffort = config.reasoningEffort?.toAssignmentUi(),
                includeReasoningContentOnRequest = config.includeReasoningContentOnRequest,
                promptPriceUsdPerMillion =
                    config.pricing.promptUsdPerMillion
                        ?.let(ApiModelPricingFormat::formatUsdPerMillion)
                        .orEmpty(),
                completionPriceUsdPerMillion =
                    config.pricing.completionUsdPerMillion
                        ?.let(ApiModelPricingFormat::formatUsdPerMillion)
                        .orEmpty(),
                cachedPromptPriceUsdPerMillion =
                    config.pricing.cachedPromptUsdPerMillion
                        ?.let(ApiModelPricingFormat::formatUsdPerMillion)
                        .orEmpty(),
            )
    }

class LocalModelAssetUiMapper
    @Inject
    constructor() {
        fun map(asset: LocalModelAsset): LocalModelAssetUi {
            val rawName = asset.metadata.huggingFaceModelName
            val parts = rawName.split("/")
            val providerName = if (parts.size >= 2) parts[0] else "Unknown"
            val modelNamePart = if (parts.size >= 2) parts.drop(1).joinToString("/") else rawName

            val format = localModelFormat(asset.metadata.modelFileFormat)
            val cleanName = localModelCleanName(modelNamePart)

            val friendlyName =
                asset.metadata.displayName.ifBlank {
                    cleanName.ifBlank { rawName }
                }

            val isImageGenerationCapable =
                LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED &&
                    LocalStableDiffusionModelPolicy.supports(asset)

            // Single diffusion-identity signal for pickers: the registry descriptor's pack id
            // when the persisted SHA matches a pin, else the pack id for a catalog config id
            // the asset still carries. Non-null marks the asset as a diffusion model.
            val imageGenerationPackId = localImageGenerationPackId(asset)

            // The persisted local registry drops each config's defaultAssignments, so derive the
            // image-gen slot membership from the descriptor; otherwise SD/SDXL/Juggernaut never
            // surface as assignable options for the Image Generation / Image Edit roles.
            val imageGenSlots = localImageGenSlots(asset = asset, isImageGenerationCapable = isImageGenerationCapable)
            val configurations =
                asset.configurations.map { config ->
                    val mapped = mapConfig(config)
                    if (mapped.defaultAssignments.isEmpty() && imageGenSlots.isNotEmpty()) {
                        mapped.copy(defaultAssignments = imageGenSlots.map { it.toAssignmentUi() })
                    } else {
                        mapped
                    }
                }

            return LocalModelAssetUi(
                metadataId = asset.metadata.id.value,
                huggingFaceModelName = rawName,
                friendlyName = friendlyName,
                providerName = providerName,
                format = format,
                remoteFileName = asset.metadata.remoteFileName,
                sizeInBytes = asset.metadata.sizeInBytes,
                configurations = configurations,
                isMultimodal = asset.metadata.isMultimodal,
                isImageGenerationCapable = isImageGenerationCapable,
                imageGenerationPackId = imageGenerationPackId,
                isSoftDeleted = asset.isSoftDeleted,
            )
        }

        private fun localModelFormat(format: ModelFileFormat): String =
            when (format) {
                ModelFileFormat.GGUF -> ModelFileFormat.GGUF.apiValue
                ModelFileFormat.LITERTLM, ModelFileFormat.LITERT_ALIAS -> "LiteRT"
                ModelFileFormat.BIN -> "BIN"
                ModelFileFormat.ONNX -> "ONNX"
                ModelFileFormat.SAFETENSORS -> "SAFETENSORS"
                ModelFileFormat.TXT -> "TXT"
            }

        private fun localModelCleanName(modelNamePart: String): String =
            modelNamePart
                .replace(LocalModelAssetConstants.dashGgufRegex, "")
                .replace(LocalModelAssetConstants.dotGgufRegex, "")
                .replace(LocalModelAssetConstants.dotLitertlmRegex, "")
                .replace(LocalModelAssetConstants.dotBinRegex, "")
                .replace(LocalModelAssetConstants.dotOnnxRegex, "")
                .replace(LocalModelAssetConstants.dotTxtRegex, "")
                .replace("-", " ")

        private fun localImageGenerationPackId(asset: LocalModelAsset): String? =
            LocalImageGenerationModelRegistry.descriptorFor(asset)?.packId
                ?: asset.configurations.firstNotNullOfOrNull { config ->
                    LocalImageGenerationModelRegistry.packIdForConfigId(config.id.value)
                }

        private fun localImageGenSlots(
            asset: LocalModelAsset,
            isImageGenerationCapable: Boolean,
        ) =
            if (isImageGenerationCapable) {
                LocalImageGenerationModelRegistry.assignableSlotsFor(asset)
            } else {
                emptyList()
            }

        fun mapConfig(config: LocalModelConfiguration): LocalModelConfigUi =
            LocalModelConfigUi(
                id = config.id.value,
                localModelId = config.localModelId.value,
                displayName = config.displayName,
                maxTokens = config.maxTokens.toString(),
                contextWindow = config.contextWindow.toString(),
                temperature = config.temperature,
                topP = config.topP,
                topK = config.topK?.toString() ?: "",
                minP = config.minP,
                repetitionPenalty = config.repetitionPenalty,
                systemPrompt = config.systemPrompt,
                thinkingEnabled = config.thinkingEnabled,
                reasoningBudget = config.reasoningBudget.toString(),
                isSystemPreset = config.isSystemPreset,
                defaultAssignments = config.defaultAssignments.map { it.toAssignmentUi() },
            )
    }
/** Domain → assignment-UI mirror mappings (ENC-524); the only conversion site. */
fun com.browntowndev.enclave.domain.model.inference.ApiProvider.toAssignmentUi(): ApiProviderUi =
    when (this) {
        com.browntowndev.enclave.domain.model.inference.ApiProvider.ANTHROPIC -> ApiProviderUi.ANTHROPIC
        com.browntowndev.enclave.domain.model.inference.ApiProvider.OPENAI -> ApiProviderUi.OPENAI
        com.browntowndev.enclave.domain.model.inference.ApiProvider.OPENROUTER -> ApiProviderUi.OPENROUTER
        com.browntowndev.enclave.domain.model.inference.ApiProvider.XAI -> ApiProviderUi.XAI
        com.browntowndev.enclave.domain.model.inference.ApiProvider.GOOGLE -> ApiProviderUi.GOOGLE
        com.browntowndev.enclave.domain.model.inference.ApiProvider.FAL -> ApiProviderUi.FAL
        com.browntowndev.enclave.domain.model.inference.ApiProvider.ZAI -> ApiProviderUi.ZAI
        com.browntowndev.enclave.domain.model.inference.ApiProvider.DEEPSEEK -> ApiProviderUi.DEEPSEEK
        com.browntowndev.enclave.domain.model.inference.ApiProvider.PROVIDED -> ApiProviderUi.PROVIDED
    }

fun com.browntowndev.enclave.domain.model.config.MediaCapability.toAssignmentUi(): MediaCapabilityUi =
    when (this) {
        com.browntowndev.enclave.domain.model.config.MediaCapability.IMAGE -> MediaCapabilityUi.IMAGE
        com.browntowndev.enclave.domain.model.config.MediaCapability.VIDEO -> MediaCapabilityUi.VIDEO
        com.browntowndev.enclave.domain.model.config.MediaCapability.MUSIC -> MediaCapabilityUi.MUSIC
    }

fun com.browntowndev.enclave.domain.model.config.MediaTask.toAssignmentUi(): MediaTaskUi =
    when (this) {
        com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE -> MediaTaskUi.TEXT_TO_IMAGE
        com.browntowndev.enclave.domain.model.config.MediaTask.EDIT_IMAGE -> MediaTaskUi.EDIT_IMAGE
        com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_VIDEO -> MediaTaskUi.TEXT_TO_VIDEO
        com.browntowndev.enclave.domain.model.config.MediaTask.IMAGE_TO_VIDEO -> MediaTaskUi.IMAGE_TO_VIDEO
    }

fun com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.toAssignmentUi(): ApiReasoningEffortUi =
    when (this) {
        com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.NONE -> ApiReasoningEffortUi.NONE
        com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.LOW -> ApiReasoningEffortUi.LOW
        com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.MEDIUM -> ApiReasoningEffortUi.MEDIUM
        com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.HIGH -> ApiReasoningEffortUi.HIGH
        com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.XHIGH -> ApiReasoningEffortUi.XHIGH
    }

fun com.browntowndev.enclave.domain.model.inference.ModelType.toAssignmentUi(): AssignmentModelTypeUi =
    when (this) {
        com.browntowndev.enclave.domain.model.inference.ModelType.VISION -> AssignmentModelTypeUi.VISION
        com.browntowndev.enclave.domain.model.inference.ModelType.DRAFT_ONE -> AssignmentModelTypeUi.DRAFT_ONE
        com.browntowndev.enclave.domain.model.inference.ModelType.DRAFT_TWO -> AssignmentModelTypeUi.DRAFT_TWO
        com.browntowndev.enclave.domain.model.inference.ModelType.MAIN -> AssignmentModelTypeUi.MAIN
        com.browntowndev.enclave.domain.model.inference.ModelType.FAST -> AssignmentModelTypeUi.FAST
        com.browntowndev.enclave.domain.model.inference.ModelType.THINKING -> AssignmentModelTypeUi.THINKING
        com.browntowndev.enclave.domain.model.inference.ModelType.FINAL_SYNTHESIS -> AssignmentModelTypeUi.FINAL_SYNTHESIS
        else -> toAssignmentUiMedia()
    }

private fun com.browntowndev.enclave.domain.model.inference.ModelType.toAssignmentUiMedia(): AssignmentModelTypeUi =
    when (this) {
        com.browntowndev.enclave.domain.model.inference.ModelType.TTS -> AssignmentModelTypeUi.TTS
        com.browntowndev.enclave.domain.model.inference.ModelType.LIVE_VOICE -> AssignmentModelTypeUi.LIVE_VOICE
        com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_GENERATION -> AssignmentModelTypeUi.IMAGE_GENERATION
        com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_EDIT -> AssignmentModelTypeUi.IMAGE_EDIT
        com.browntowndev.enclave.domain.model.inference.ModelType.VIDEO_GENERATION -> AssignmentModelTypeUi.VIDEO_GENERATION
        com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_TO_VIDEO -> AssignmentModelTypeUi.IMAGE_TO_VIDEO
        com.browntowndev.enclave.domain.model.inference.ModelType.MUSIC_GENERATION -> AssignmentModelTypeUi.MUSIC_GENERATION
        else -> AssignmentModelTypeUi.UNASSIGNED
    }

fun com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration.toAssignmentUi(): OpenRouterRoutingConfigurationUi =
    OpenRouterRoutingConfigurationUi(
        providerSort =
            when (providerSort) {
                com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.PRICE -> OpenRouterProviderSortUi.PRICE
                com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.LATENCY -> OpenRouterProviderSortUi.LATENCY
                com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.THROUGHPUT -> OpenRouterProviderSortUi.THROUGHPUT
            },
        allowFallbacks = allowFallbacks,
        requireParameters = requireParameters,
        dataCollectionPolicy =
            when (dataCollectionPolicy) {
                com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy.ALLOW -> OpenRouterDataCollectionPolicyUi.ALLOW
                com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy.DENY -> OpenRouterDataCollectionPolicyUi.DENY
            },
        zeroDataRetention = zeroDataRetention,
        preferredProvider = preferredProvider,
    )


/** Reverse mappings back to domain types for feature-layer handlers (ENC-524). */
fun ApiProviderUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ApiProvider =
    when (this) {
        ApiProviderUi.ANTHROPIC -> com.browntowndev.enclave.domain.model.inference.ApiProvider.ANTHROPIC
        ApiProviderUi.OPENAI -> com.browntowndev.enclave.domain.model.inference.ApiProvider.OPENAI
        ApiProviderUi.OPENROUTER -> com.browntowndev.enclave.domain.model.inference.ApiProvider.OPENROUTER
        ApiProviderUi.XAI -> com.browntowndev.enclave.domain.model.inference.ApiProvider.XAI
        ApiProviderUi.GOOGLE -> com.browntowndev.enclave.domain.model.inference.ApiProvider.GOOGLE
        ApiProviderUi.FAL -> com.browntowndev.enclave.domain.model.inference.ApiProvider.FAL
        ApiProviderUi.ZAI -> com.browntowndev.enclave.domain.model.inference.ApiProvider.ZAI
        ApiProviderUi.DEEPSEEK -> com.browntowndev.enclave.domain.model.inference.ApiProvider.DEEPSEEK
        ApiProviderUi.PROVIDED -> com.browntowndev.enclave.domain.model.inference.ApiProvider.PROVIDED
    }

fun MediaCapabilityUi.toDomain(): com.browntowndev.enclave.domain.model.config.MediaCapability =
    when (this) {
        MediaCapabilityUi.IMAGE -> com.browntowndev.enclave.domain.model.config.MediaCapability.IMAGE
        MediaCapabilityUi.VIDEO -> com.browntowndev.enclave.domain.model.config.MediaCapability.VIDEO
        MediaCapabilityUi.MUSIC -> com.browntowndev.enclave.domain.model.config.MediaCapability.MUSIC
    }

fun MediaTaskUi.toDomain(): com.browntowndev.enclave.domain.model.config.MediaTask =
    when (this) {
        MediaTaskUi.TEXT_TO_IMAGE -> com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_IMAGE
        MediaTaskUi.EDIT_IMAGE -> com.browntowndev.enclave.domain.model.config.MediaTask.EDIT_IMAGE
        MediaTaskUi.TEXT_TO_VIDEO -> com.browntowndev.enclave.domain.model.config.MediaTask.TEXT_TO_VIDEO
        MediaTaskUi.IMAGE_TO_VIDEO -> com.browntowndev.enclave.domain.model.config.MediaTask.IMAGE_TO_VIDEO
    }

fun ApiReasoningEffortUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort =
    when (this) {
        ApiReasoningEffortUi.NONE -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.NONE
        ApiReasoningEffortUi.LOW -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.LOW
        ApiReasoningEffortUi.MEDIUM -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.MEDIUM
        ApiReasoningEffortUi.HIGH -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.HIGH
        ApiReasoningEffortUi.XHIGH -> com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort.XHIGH
    }

fun AssignmentModelTypeUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ModelType =
    when (this) {
        AssignmentModelTypeUi.VISION -> com.browntowndev.enclave.domain.model.inference.ModelType.VISION
        AssignmentModelTypeUi.DRAFT_ONE -> com.browntowndev.enclave.domain.model.inference.ModelType.DRAFT_ONE
        AssignmentModelTypeUi.DRAFT_TWO -> com.browntowndev.enclave.domain.model.inference.ModelType.DRAFT_TWO
        AssignmentModelTypeUi.MAIN -> com.browntowndev.enclave.domain.model.inference.ModelType.MAIN
        AssignmentModelTypeUi.FAST -> com.browntowndev.enclave.domain.model.inference.ModelType.FAST
        AssignmentModelTypeUi.THINKING -> com.browntowndev.enclave.domain.model.inference.ModelType.THINKING
        AssignmentModelTypeUi.FINAL_SYNTHESIS -> com.browntowndev.enclave.domain.model.inference.ModelType.FINAL_SYNTHESIS
        else -> toDomainMedia()
    }

private fun AssignmentModelTypeUi.toDomainMedia(): com.browntowndev.enclave.domain.model.inference.ModelType =
    when (this) {
        AssignmentModelTypeUi.TTS -> com.browntowndev.enclave.domain.model.inference.ModelType.TTS
        AssignmentModelTypeUi.LIVE_VOICE -> com.browntowndev.enclave.domain.model.inference.ModelType.LIVE_VOICE
        AssignmentModelTypeUi.IMAGE_GENERATION -> com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_GENERATION
        AssignmentModelTypeUi.IMAGE_EDIT -> com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_EDIT
        AssignmentModelTypeUi.VIDEO_GENERATION -> com.browntowndev.enclave.domain.model.inference.ModelType.VIDEO_GENERATION
        AssignmentModelTypeUi.IMAGE_TO_VIDEO -> com.browntowndev.enclave.domain.model.inference.ModelType.IMAGE_TO_VIDEO
        AssignmentModelTypeUi.MUSIC_GENERATION -> com.browntowndev.enclave.domain.model.inference.ModelType.MUSIC_GENERATION
        else -> com.browntowndev.enclave.domain.model.inference.ModelType.UNASSIGNED
    }

fun OpenRouterRoutingConfigurationUi.toDomain(): com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration =
    com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration(
        providerSort =
            when (providerSort) {
                OpenRouterProviderSortUi.PRICE -> com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.PRICE
                OpenRouterProviderSortUi.LATENCY -> com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.LATENCY
                OpenRouterProviderSortUi.THROUGHPUT -> com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort.THROUGHPUT
            },
        allowFallbacks = allowFallbacks,
        requireParameters = requireParameters,
        dataCollectionPolicy =
            when (dataCollectionPolicy) {
                OpenRouterDataCollectionPolicyUi.ALLOW -> com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy.ALLOW
                OpenRouterDataCollectionPolicyUi.DENY -> com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy.DENY
            },
        zeroDataRetention = zeroDataRetention,
        preferredProvider = preferredProvider,
    )

/**
 * Boundary mapping from the assignment UI model to the canonical application draft: the
 * single site that parses preset pricing strings and maps UI custom headers to pairs.
 * Presentation-only fields (`thinkingEnabled`, `isFreshPreset`) drop here. Settings saves
 * feed the returned draft to SaveApiPresetUseCase, which owns the draft-to-domain
 * conversion via the canonical application-layer converter.
 */
fun ApiModelConfigUi.toApiPresetDraft(): ApiPresetDraft =
    ApiPresetDraft(
        id = ApiModelConfigurationId(id),
        credentialsId = ApiCredentialsId(credentialsId),
        modelId = modelId,
        isMultimodal = isMultimodal,
        displayName = displayName,
        maxTokens = maxTokens,
        contextWindow = contextWindow,
        temperature = temperature,
        topP = topP,
        topK = topK,
        minP = minP,
        frequencyPenalty = frequencyPenalty,
        presencePenalty = presencePenalty,
        maxTokensDisabled = maxTokensDisabled,
        temperatureDisabled = temperatureDisabled,
        topPDisabled = topPDisabled,
        topKDisabled = topKDisabled,
        minPDisabled = minPDisabled,
        frequencyPenaltyDisabled = frequencyPenaltyDisabled,
        presencePenaltyDisabled = presencePenaltyDisabled,
        systemPrompt = systemPrompt,
        reasoningEffort = reasoningEffort?.toDomain(),
        includeReasoningContentOnRequest = includeReasoningContentOnRequest,
        customHeaders = customHeaders.map { it.key to it.value },
        openRouterRouting = openRouterRouting.toDomain(),
        pricing =
            ApiModelSavedPricing(
                promptUsdPerMillion = ApiModelPricingFormat.parseUsdPerMillion(promptPriceUsdPerMillion),
                completionUsdPerMillion = ApiModelPricingFormat.parseUsdPerMillion(completionPriceUsdPerMillion),
                cachedPromptUsdPerMillion = ApiModelPricingFormat.parseUsdPerMillion(cachedPromptPriceUsdPerMillion),
            ),
    )

/**
 * Inverse of [ApiModelAssetUiMapper.mapConfig] for assignment-UI round-trips. Delegates to
 * the canonical application draft conversion ([toApiPresetDraft] +
 * [com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration]) with
 * [ApiPresetRoutingPolicy.VERBATIM]: a UI model carries no provider, so routing is preserved
 * exactly instead of being provider-gated/pinned. Persisted saves must go through
 * SaveApiPresetUseCase or BulkAssignApiProviderUseCase, which supply the provider and use
 * gate-and-pin routing.
 */
fun ApiModelConfigUi.toDomain(): com.browntowndev.enclave.domain.model.config.ApiModelConfiguration =
    toApiPresetDraft().toApiModelConfiguration(
        apiCredentialsId = ApiCredentialsId(credentialsId),
        routingPolicy = ApiPresetRoutingPolicy.VERBATIM,
    )

fun DiscoveredApiModel.toUi(): DiscoveredApiModelUi {
    val provider = if (id.contains("/")) id.substringBefore("/") else null
    return DiscoveredApiModelUi(
        modelId = id,
        name = name,
        contextWindowTokens = contextWindowTokens,
        maxOutputTokens = maxOutputTokens,
        created = created,
        promptPrice = promptPrice,
        completionPrice = completionPrice,
        cachedPromptPrice = cachedPromptPrice,
        providerName = provider,
        isMultimodal = isMultimodal,
        isChatCapable = isChatCapable,
        isImageGenerationCapable = isImageGenerationCapable,
        isVideoGenerationCapable = isVideoGenerationCapable,
        isAudioGenerationCapable = isAudioGenerationCapable,
        tasks = tasks.map { it.toAssignmentUi() }.toSet(),
    )
}

/**
 * Inverse of [DiscoveredApiModel.toUi]; sits beside it so the pair cannot drift.
 * [DiscoveredApiModelUi.providerName] is presentation-derived (from the id prefix
 * in [DiscoveredApiModel.toUi]) and has no domain counterpart, so it drops here.
 */
fun DiscoveredApiModelUi.toDomain(): DiscoveredApiModel =
    DiscoveredApiModel(
        id = modelId,
        name = name,
        contextWindowTokens = contextWindowTokens,
        maxOutputTokens = maxOutputTokens,
        created = created,
        promptPrice = promptPrice,
        completionPrice = completionPrice,
        cachedPromptPrice = cachedPromptPrice,
        isMultimodal = isMultimodal,
        isChatCapable = isChatCapable,
        isImageGenerationCapable = isImageGenerationCapable,
        isVideoGenerationCapable = isVideoGenerationCapable,
        isAudioGenerationCapable = isAudioGenerationCapable,
        tasks = tasks.map { it.toDomain() }.toSet(),
    )

/**
 * Normalizes a preset against its discovered model: multimodal flag, context
 * window, and the three pricing fields adopt discovered values when present.
 * Single implementation shared by onboarding and settings (settings converts
 * domain discoveries via [DiscoveredApiModel.toUi] and delegates here).
 */
fun ApiModelConfigUi.normalizeFromDiscoveredModels(models: List<DiscoveredApiModelUi>): ApiModelConfigUi {
    val discovered = models.find { it.modelId == modelId } ?: return this
    return copy(
        isMultimodal = discovered.isMultimodal ?: isMultimodal,
        contextWindow = discovered.contextWindowTokens?.toString() ?: contextWindow,
        promptPriceUsdPerMillion =
            discovered.promptPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: promptPriceUsdPerMillion,
        completionPriceUsdPerMillion =
            discovered.completionPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: completionPriceUsdPerMillion,
        cachedPromptPriceUsdPerMillion =
            discovered.cachedPromptPrice?.let(ApiModelPricingFormat::formatUsdPerMillion)
                ?: cachedPromptPriceUsdPerMillion,
    )
}

fun ApiReasoningPolicy.toUi(): ApiReasoningPolicyUi =
    ApiReasoningPolicyUi(
        controlStyle =
            when (controlStyle) {
                ApiReasoningControlStyle.STANDARD -> ApiReasoningControlStyleUi.STANDARD
                ApiReasoningControlStyle.XAI_MULTI_AGENT -> ApiReasoningControlStyleUi.XAI_MULTI_AGENT
            },
        supportedEfforts = supportedEfforts.map { it.toAssignmentUi() },
        defaultEffort = defaultEffort.toAssignmentUi(),
    )

fun ApiModelParameterSupport.toUi(): ApiModelParameterSupportUi =
    ApiModelParameterSupportUi(
        reasoningPolicy = reasoningPolicy.toUi(),
        supportsMaxTokens = supportsMaxTokens,
        supportsTemperature = supportsTemperature,
        supportsTopP = supportsTopP,
        supportsTopK = supportsTopK,
        supportsMinP = supportsMinP,
        supportsFrequencyPenalty = supportsFrequencyPenalty,
        supportsPresencePenalty = supportsPresencePenalty,
        supportsReasoningEffort = supportsReasoningEffort,
    )

fun OpenRouterModelEndpoint.toUi(): OpenRouterModelEndpointUi =
    OpenRouterModelEndpointUi(
        providerName = providerName,
        providerSlug = providerSlug,
        contextLength = contextLength,
        promptPriceUsdPerMillion = promptPriceUsdPerMillion,
        completionPriceUsdPerMillion = completionPriceUsdPerMillion,
        quantization = quantization,
        isOperational = isOperational,
        uptime1d = uptime1d,
        latency30m = latency30m,
        throughput30m = throughput30m,
    )
