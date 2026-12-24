package com.browntowndev.enclave.core.ui.component.assignment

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
        // Legacy FAST/THINKING values converge on the single DEFAULT slot (ENC-649).
        com.browntowndev.enclave.domain.model.inference.ModelType.DEFAULT,
        com.browntowndev.enclave.domain.model.inference.ModelType.FAST,
        com.browntowndev.enclave.domain.model.inference.ModelType.THINKING,
        -> AssignmentModelTypeUi.DEFAULT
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
