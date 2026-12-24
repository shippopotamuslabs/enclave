package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.domain.model.inference.ModelType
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
    CORE_IDENTITY,
    PREFERENCES,
    FACTS,
    PROJECT_CONTEXT,
    PSYCH_PROFILE,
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

/** Mirror of domain model source (ENC-651); PROVIDED added by ENC-1148 so the round trip stays total/injective. */
@Immutable
enum class ModelSourceUi {
    ON_DEVICE,
    API,
    PROVIDED,
}

@Immutable
enum class ModelTypeUi(
    val displayLabel: String,
) {
    MAIN("Synthesis"),
    DEFAULT("Default"),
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

internal val MODEL_TYPE_UI_BY_DOMAIN: Map<ModelType, ModelTypeUi> =
    mapOf(
        ModelType.MAIN to ModelTypeUi.MAIN,
        ModelType.DEFAULT to ModelTypeUi.DEFAULT,
        // Legacy FAST/THINKING rows converge on the single DEFAULT slot (ENC-649).
        ModelType.FAST to ModelTypeUi.DEFAULT,
        ModelType.THINKING to ModelTypeUi.DEFAULT,
        ModelType.VISION to ModelTypeUi.VISION,
        ModelType.TTS to ModelTypeUi.TTS,
        ModelType.LIVE_VOICE to ModelTypeUi.LIVE_VOICE,
        ModelType.IMAGE_GENERATION to ModelTypeUi.IMAGE_GENERATION,
        ModelType.IMAGE_EDIT to ModelTypeUi.IMAGE_EDIT,
        ModelType.VIDEO_GENERATION to ModelTypeUi.VIDEO_GENERATION,
        ModelType.IMAGE_TO_VIDEO to ModelTypeUi.IMAGE_TO_VIDEO,
        ModelType.MUSIC_GENERATION to ModelTypeUi.MUSIC_GENERATION,
        ModelType.DRAFT_ONE to ModelTypeUi.DRAFT_ONE,
        ModelType.DRAFT_TWO to ModelTypeUi.DRAFT_TWO,
        ModelType.FINAL_SYNTHESIS to ModelTypeUi.FINAL_SYNTHESIS,
        ModelType.UNASSIGNED to ModelTypeUi.UNASSIGNED,
    )

@Immutable
data class ConfiguredModelUi(
    val id: String,
    val displayName: String,
    val modelId: String,
    val isMultimodal: Boolean,
)

@Immutable
data class ProfileCostEstimateUi(
    val estimatedInputTokens: Int,
    val estimatedOutputTokens: Int,
    val estimatedCostUsd: String?,
    val selectedConversationCount: Int,
    val totalConversationCount: Int,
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

/** Replacement-config ids confirmed from the reassignment dialog, by source kind. */
@Immutable
data class ReassignmentIds(
    val localConfigId: String?,
    val apiConfigId: String?,
    val mediaProviderId: String?,
)
