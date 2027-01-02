package com.browntowndev.enclave.core.ui.component.assignment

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

fun OpenAiApiModeUi.toDomain(): com.browntowndev.enclave.domain.model.config.OpenAiApiMode =
    when (this) {
        OpenAiApiModeUi.RESPONSES -> com.browntowndev.enclave.domain.model.config.OpenAiApiMode.RESPONSES
        OpenAiApiModeUi.CHAT_COMPLETIONS -> com.browntowndev.enclave.domain.model.config.OpenAiApiMode.CHAT_COMPLETIONS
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
        AssignmentModelTypeUi.DEFAULT -> com.browntowndev.enclave.domain.model.inference.ModelType.DEFAULT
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
