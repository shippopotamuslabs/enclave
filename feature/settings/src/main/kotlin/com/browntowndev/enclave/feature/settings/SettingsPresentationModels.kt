package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.profile.ProfileCostEstimate
import com.browntowndev.enclave.domain.model.settings.AppTheme

@Immutable
enum class AppThemeUi {
    SYSTEM,
    DYNAMIC,
    DARK,
    LIGHT,
}

internal fun AppTheme.toUi(): AppThemeUi =
    when (this) {
        AppTheme.SYSTEM -> AppThemeUi.SYSTEM
        AppTheme.DYNAMIC -> AppThemeUi.DYNAMIC
        AppTheme.DARK -> AppThemeUi.DARK
        AppTheme.LIGHT -> AppThemeUi.LIGHT
    }

internal fun AppThemeUi.toDomain(): AppTheme =
    when (this) {
        AppThemeUi.SYSTEM -> AppTheme.SYSTEM
        AppThemeUi.DYNAMIC -> AppTheme.DYNAMIC
        AppThemeUi.DARK -> AppTheme.DARK
        AppThemeUi.LIGHT -> AppTheme.LIGHT
    }

/** Mirror of domain memory category (ENC-651); mapped at the ViewModel/delegate boundary. */
@Immutable
enum class MemoryCategoryUi {
    CORE_IDENTITY, PREFERENCES, FACTS, PROJECT_CONTEXT, PSYCH_PROFILE,
}

internal fun com.browntowndev.enclave.domain.model.memory.MemoryCategory.toUi(): MemoryCategoryUi =
    when (this) {
        com.browntowndev.enclave.domain.model.memory.MemoryCategory.CORE_IDENTITY -> MemoryCategoryUi.CORE_IDENTITY
        com.browntowndev.enclave.domain.model.memory.MemoryCategory.PREFERENCES -> MemoryCategoryUi.PREFERENCES
        com.browntowndev.enclave.domain.model.memory.MemoryCategory.FACTS -> MemoryCategoryUi.FACTS
        com.browntowndev.enclave.domain.model.memory.MemoryCategory.PROJECT_CONTEXT -> MemoryCategoryUi.PROJECT_CONTEXT
        com.browntowndev.enclave.domain.model.memory.MemoryCategory.PSYCH_PROFILE -> MemoryCategoryUi.PSYCH_PROFILE
    }

internal fun MemoryCategoryUi.toDomain(): com.browntowndev.enclave.domain.model.memory.MemoryCategory =
    when (this) {
        MemoryCategoryUi.CORE_IDENTITY -> com.browntowndev.enclave.domain.model.memory.MemoryCategory.CORE_IDENTITY
        MemoryCategoryUi.PREFERENCES -> com.browntowndev.enclave.domain.model.memory.MemoryCategory.PREFERENCES
        MemoryCategoryUi.FACTS -> com.browntowndev.enclave.domain.model.memory.MemoryCategory.FACTS
        MemoryCategoryUi.PROJECT_CONTEXT -> com.browntowndev.enclave.domain.model.memory.MemoryCategory.PROJECT_CONTEXT
        MemoryCategoryUi.PSYCH_PROFILE -> com.browntowndev.enclave.domain.model.memory.MemoryCategory.PSYCH_PROFILE
    }

/** Mirror of domain system-prompt option (ENC-651). */
@Immutable
enum class SystemPromptOptionUi(
    val displayName: String,
) {
    CUSTOM("Custom"),
    CONCISE("Concise"),
    FORMAL("Formal"),
    RIGOROUS("Rigorous"),
}

internal fun com.browntowndev.enclave.domain.model.settings.SystemPromptOption.toUi(): SystemPromptOptionUi =
    when (this) {
        com.browntowndev.enclave.domain.model.settings.SystemPromptOption.CUSTOM -> SystemPromptOptionUi.CUSTOM
        com.browntowndev.enclave.domain.model.settings.SystemPromptOption.CONCISE -> SystemPromptOptionUi.CONCISE
        com.browntowndev.enclave.domain.model.settings.SystemPromptOption.FORMAL -> SystemPromptOptionUi.FORMAL
        com.browntowndev.enclave.domain.model.settings.SystemPromptOption.RIGOROUS -> SystemPromptOptionUi.RIGOROUS
    }

internal fun SystemPromptOptionUi.toDomain(): com.browntowndev.enclave.domain.model.settings.SystemPromptOption =
    when (this) {
        SystemPromptOptionUi.CUSTOM -> com.browntowndev.enclave.domain.model.settings.SystemPromptOption.CUSTOM
        SystemPromptOptionUi.CONCISE -> com.browntowndev.enclave.domain.model.settings.SystemPromptOption.CONCISE
        SystemPromptOptionUi.FORMAL -> com.browntowndev.enclave.domain.model.settings.SystemPromptOption.FORMAL
        SystemPromptOptionUi.RIGOROUS -> com.browntowndev.enclave.domain.model.settings.SystemPromptOption.RIGOROUS
    }

/** Mirror of domain search provider (ENC-651). */
@Immutable
enum class SearchProviderUi(
    val displayName: String,
) {
    TAVILY("Tavily"),
    EXA("Exa"),
}

internal fun com.browntowndev.enclave.domain.model.settings.SearchProvider.toUi(): SearchProviderUi =
    when (this) {
        com.browntowndev.enclave.domain.model.settings.SearchProvider.TAVILY -> SearchProviderUi.TAVILY
        com.browntowndev.enclave.domain.model.settings.SearchProvider.EXA -> SearchProviderUi.EXA
    }

internal fun SearchProviderUi.toDomain(): com.browntowndev.enclave.domain.model.settings.SearchProvider =
    when (this) {
        SearchProviderUi.TAVILY -> com.browntowndev.enclave.domain.model.settings.SearchProvider.TAVILY
        SearchProviderUi.EXA -> com.browntowndev.enclave.domain.model.settings.SearchProvider.EXA
    }

/** Mirror of domain transcription mode (ENC-1157). */
@Immutable
enum class TranscriptionModeUi(
    val displayName: String,
) {
    LOCAL("Local"),
    CLOUD("Cloud"),
}

internal fun TranscriptionModeUi.toDomain(): com.browntowndev.enclave.domain.model.settings.TranscriptionMode =
    when (this) {
        TranscriptionModeUi.LOCAL -> com.browntowndev.enclave.domain.model.settings.TranscriptionMode.LOCAL
        TranscriptionModeUi.CLOUD -> com.browntowndev.enclave.domain.model.settings.TranscriptionMode.CLOUD
    }

internal fun com.browntowndev.enclave.domain.model.settings.TranscriptionMode.toUi(): TranscriptionModeUi =
    when (this) {
        com.browntowndev.enclave.domain.model.settings.TranscriptionMode.LOCAL -> TranscriptionModeUi.LOCAL
        com.browntowndev.enclave.domain.model.settings.TranscriptionMode.CLOUD -> TranscriptionModeUi.CLOUD
    }

/** Mirror of domain dictation style (ENC-1157). */
@Immutable
enum class DictationStyleUi(
    val displayName: String,
) {
    RAW("Raw"),
    POLISHED("Polished"),
}

internal fun DictationStyleUi.toDomain(): com.browntowndev.enclave.domain.model.settings.DictationStyle =
    when (this) {
        DictationStyleUi.RAW -> com.browntowndev.enclave.domain.model.settings.DictationStyle.RAW
        DictationStyleUi.POLISHED -> com.browntowndev.enclave.domain.model.settings.DictationStyle.POLISHED
    }

internal fun com.browntowndev.enclave.domain.model.settings.DictationStyle.toUi(): DictationStyleUi =
    when (this) {
        com.browntowndev.enclave.domain.model.settings.DictationStyle.RAW -> DictationStyleUi.RAW
        com.browntowndev.enclave.domain.model.settings.DictationStyle.POLISHED -> DictationStyleUi.POLISHED
    }

/** Mirror of domain model source (ENC-651); PROVIDED added by ENC-1148 so the round trip stays total/injective. */
@Immutable
enum class ModelSourceUi {
    ON_DEVICE, API, PROVIDED,
}

internal fun com.browntowndev.enclave.domain.model.inference.ModelSource.toUi(): ModelSourceUi =
    when (this) {
        com.browntowndev.enclave.domain.model.inference.ModelSource.ON_DEVICE -> ModelSourceUi.ON_DEVICE
        com.browntowndev.enclave.domain.model.inference.ModelSource.API -> ModelSourceUi.API
        com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED -> ModelSourceUi.PROVIDED
    }

internal fun ModelSourceUi.toDomain(): com.browntowndev.enclave.domain.model.inference.ModelSource =
    when (this) {
        ModelSourceUi.ON_DEVICE -> com.browntowndev.enclave.domain.model.inference.ModelSource.ON_DEVICE
        ModelSourceUi.API -> com.browntowndev.enclave.domain.model.inference.ModelSource.API
        ModelSourceUi.PROVIDED -> com.browntowndev.enclave.domain.model.inference.ModelSource.PROVIDED
    }

@Immutable
enum class ModelTypeUi(
    val displayLabel: String,
) {
    MAIN("Synthesis"),
    FAST("Fast"),
    THINKING("Thinking"),
    VISION("Vision (API)"),
    TTS("Text-to-Speech"),
    LIVE_VOICE("Live Voice"),
    IMAGE_GENERATION("Image Generation"),
    IMAGE_EDIT("Image Edit"),
    VIDEO_GENERATION("Video Generation"),
    IMAGE_TO_VIDEO("Image to Video"),
    MUSIC_GENERATION("Music Generation"),
    DRAFT_ONE("Draft 1"),
    DRAFT_TWO("Draft 2"),
    FINAL_SYNTHESIS("Final Refinement"),
    UNASSIGNED("Unassigned"),
}

internal fun ModelType.toUi(): ModelTypeUi =
    when (this) {
        ModelType.MAIN -> ModelTypeUi.MAIN
        ModelType.FAST -> ModelTypeUi.FAST
        ModelType.THINKING -> ModelTypeUi.THINKING
        ModelType.VISION -> ModelTypeUi.VISION
        ModelType.TTS -> ModelTypeUi.TTS
        ModelType.LIVE_VOICE -> ModelTypeUi.LIVE_VOICE
        ModelType.IMAGE_GENERATION -> ModelTypeUi.IMAGE_GENERATION
        ModelType.IMAGE_EDIT -> ModelTypeUi.IMAGE_EDIT
        ModelType.VIDEO_GENERATION -> ModelTypeUi.VIDEO_GENERATION
        ModelType.IMAGE_TO_VIDEO -> ModelTypeUi.IMAGE_TO_VIDEO
        ModelType.MUSIC_GENERATION -> ModelTypeUi.MUSIC_GENERATION
        ModelType.DRAFT_ONE -> ModelTypeUi.DRAFT_ONE
        ModelType.DRAFT_TWO -> ModelTypeUi.DRAFT_TWO
        ModelType.FINAL_SYNTHESIS -> ModelTypeUi.FINAL_SYNTHESIS
        ModelType.UNASSIGNED -> ModelTypeUi.UNASSIGNED
    }

internal fun ModelTypeUi.toDomain(): ModelType =
    when (this) {
        ModelTypeUi.MAIN -> ModelType.MAIN
        ModelTypeUi.FAST -> ModelType.FAST
        ModelTypeUi.THINKING -> ModelType.THINKING
        ModelTypeUi.VISION -> ModelType.VISION
        ModelTypeUi.TTS -> ModelType.TTS
        ModelTypeUi.LIVE_VOICE -> ModelType.LIVE_VOICE
        ModelTypeUi.IMAGE_GENERATION -> ModelType.IMAGE_GENERATION
        ModelTypeUi.IMAGE_EDIT -> ModelType.IMAGE_EDIT
        ModelTypeUi.VIDEO_GENERATION -> ModelType.VIDEO_GENERATION
        ModelTypeUi.IMAGE_TO_VIDEO -> ModelType.IMAGE_TO_VIDEO
        ModelTypeUi.MUSIC_GENERATION -> ModelType.MUSIC_GENERATION
        ModelTypeUi.DRAFT_ONE -> ModelType.DRAFT_ONE
        ModelTypeUi.DRAFT_TWO -> ModelType.DRAFT_TWO
        ModelTypeUi.FINAL_SYNTHESIS -> ModelType.FINAL_SYNTHESIS
        ModelTypeUi.UNASSIGNED -> ModelType.UNASSIGNED
    }

@Immutable
data class ConfiguredModelUi(
    val id: String,
    val displayName: String,
    val modelId: String,
    val isMultimodal: Boolean,
)

internal fun ApiModelConfiguration.toUi(): ConfiguredModelUi =
    ConfiguredModelUi(
        id = id.value,
        displayName = displayName,
        modelId = modelId,
        isMultimodal = isMultimodal,
    )

@Immutable
data class ProfileCostEstimateUi(
    val estimatedInputTokens: Int,
    val estimatedOutputTokens: Int,
    val estimatedCostUsd: String?,
    val selectedConversationCount: Int,
    val totalConversationCount: Int,
)

internal fun ProfileCostEstimate.toUi(): ProfileCostEstimateUi =
    ProfileCostEstimateUi(
        estimatedInputTokens = estimatedInputTokens,
        estimatedOutputTokens = estimatedOutputTokens,
        estimatedCostUsd = estimatedCostUsd?.toString(),
        selectedConversationCount = selectedConversationCount,
        totalConversationCount = totalConversationCount,
    )

@Immutable
sealed interface ReDownloadProgressUi {
    data object Idle : ReDownloadProgressUi

    data object Preparing : ReDownloadProgressUi

    /** Work enqueued but not running (e.g. waiting on wifi): dedupe marker, never Downloading. */
    data object Queued : ReDownloadProgressUi

    data class Downloading(
        val progress: Float,
    ) : ReDownloadProgressUi

    data class Finalizing(
        val progress: Float?,
    ) : ReDownloadProgressUi

    data object Complete : ReDownloadProgressUi

    data class Failed(
        val error: String,
    ) : ReDownloadProgressUi
}

/** Single presentation state for model re-download progress (ENC-232). */
@Immutable
data class ReDownloadUiState(
    val modelStates: Map<String, ReDownloadProgressUi> = emptyMap(),
    val packStates: Map<String, ReDownloadProgressUi> = emptyMap(),
)
