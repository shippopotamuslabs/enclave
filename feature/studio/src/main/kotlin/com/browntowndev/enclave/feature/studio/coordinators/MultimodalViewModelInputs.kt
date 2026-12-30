package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackPromptUi
import com.browntowndev.enclave.feature.studio.LibraryAlbumUi
import com.browntowndev.enclave.feature.studio.StudioCapablePresetsUi
import com.browntowndev.enclave.feature.studio.StudioMediaUi
import com.browntowndev.enclave.feature.studio.VideoGenerationState

internal data class PromptCoreInputs(
    val prompt: String,
    val mediaType: MediaCapability,
    val settings: GenerationSettings,
)

internal data class PromptMetaInputs(
    val selectedTemplateId: String?,
    val isSettingsOpen: Boolean,
    val continualMode: Boolean,
    val referenceMediaType: MediaCapability?,
)

internal data class PromptInputs(
    val prompt: String,
    val mediaType: MediaCapability,
    val settings: GenerationSettings,
    val selectedTemplateId: String?,
    val isSettingsOpen: Boolean,
    val continualMode: Boolean,
    val referenceMediaType: MediaCapability?,
)

internal data class GenerationInputs(
    val isGenerating: Boolean,
    val lastSubmittedPrompt: String?,
    val isContinualGenerationActive: Boolean,
    val error: String?,
    val generationProgressLabel: String?,
    val activeGenerationExpectedCount: Int,
    val activeGenerationBaselineMediaCount: Int,
    val videoGenerationState: VideoGenerationState,
)

internal data class SelectionInputs(
    val sessionMedia: List<StudioMediaUi>,
    val sessionSavedAssetIds: Set<String>,
    val selectedMediaItemIds: Set<String>,
    val albums: List<LibraryAlbumUi>,
    val isSaveBottomSheetOpen: Boolean,
)

internal data class CapabilitiesPlaybackInputs(
    val capabilities: ProviderCapabilities?,
    val isCapabilitiesLoading: Boolean,
    val activeModelDisplayName: String? = null,
    val hasModelPicker: Boolean = false,
)

internal data class PlaybackInputs(
    val capabilities: ProviderCapabilities?,
    val isCapabilitiesLoading: Boolean,
    val speechState: SpeechState,
    val isPlayingTts: Boolean,
    val hasImageEditModel: Boolean,
    val hasImageToVideoModel: Boolean,
    val activeModelDisplayName: String? = null,
    val hasModelPicker: Boolean = false,
)

internal data class OverrideInputs(
    val modelPickerAssets: StudioCapablePresetsUi = StudioCapablePresetsUi(),
    val isModelPickerVisible: Boolean = false,
    val selectedModelIdInPicker: String? = null,
    val resolvedModelTypeLabel: String? = null,
)

internal data class OptionalPackInputs(
    val isImageGenerationConfigured: Boolean,
    val optionalPackPrompt: InFeatureOptionalPackPromptUi?,
)
