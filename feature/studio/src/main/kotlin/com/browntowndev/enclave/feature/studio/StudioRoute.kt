package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Feature route host for the Studio destination (ENC-891): binds its own
 * [MultimodalViewModel] (scoped to the Studio destination entry, as when
 * the app navigation graph bound it), runs the nav-argument init effect
 * from the parsed primitives the graph hands it (the graph decodes
 * the rehydrate JSON strings into lists), collects state and
 * one-shot moderation events, and renders the pure [StudioScreen] with
 * state + one [StudioActions] contract.
 */
@Composable
fun StudioRoute(
    onNavigateToHistory: () -> Unit,
    onNavigateToGallery: () -> Unit,
    onMediaClick: (String) -> Unit,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    onNavigateToSettings: () -> Unit,
    editAssetId: String? = null,
    animateAssetId: String? = null,
    animatePrompt: String? = null,
    autoAnimate: Boolean = false,
    rehydrateIds: List<String>? = null,
    rehydrateUris: List<String>? = null,
    rehydrateTypes: List<String>? = null,
    rehydratePrompts: List<String>? = null,
    viewModel: MultimodalViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isStudioInitialized by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(
        editAssetId,
        animateAssetId,
        animatePrompt,
        autoAnimate,
        rehydrateIds,
        rehydrateUris,
        rehydrateTypes,
        rehydratePrompts,
    ) {
        if (editAssetId != null || rehydrateUris != null) {
            val ids = rehydrateIds ?: emptyList()
            val uris = rehydrateUris ?: emptyList()
            val types = rehydrateTypes ?: emptyList()
            val prompts = rehydratePrompts ?: emptyList()

            viewModel.onEditMedia(
                assetId = editAssetId,
                rehydrateIds = ids,
                rehydrateUris = uris,
                rehydrateTypes = types,
                rehydratePrompts = prompts,
            )
            isStudioInitialized = true
        } else if (animateAssetId != null) {
            viewModel.onAnimateMedia(
                assetId = animateAssetId,
                autoAnimate = autoAnimate,
                customPrompt = animatePrompt,
            )
            isStudioInitialized = true
        } else if (!isStudioInitialized) {
            viewModel.clearSessionIfIdle()
            isStudioInitialized = true
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.moderationEvents.collect { event ->
            if (event is ModerationEvent.Blocked) {
                onShowSnackbar(MODERATION_REJECTED_MESSAGE, null, null)
            }
        }
    }

    StudioScreen(
        uiState = uiState,
        onNavigateToHistory = onNavigateToHistory,
        onNavigateToGallery = onNavigateToGallery,
        onMediaClick = onMediaClick,
        onShowSnackbar = onShowSnackbar,
        onNavigateToSettings = onNavigateToSettings,
        actions =
            StudioActions(
                optionalPackActions = viewModel.optionalPackActions,
                onPromptChange = viewModel::onPromptChange,
                onUpdateReferenceImage = viewModel::onUpdateReferenceImage,
                onMicClick = viewModel::onMicClick,
                onGenerate = viewModel::generate,
                onClearError = viewModel::clearError,
                onGenerativeScrollThresholdVisible = viewModel::onGenerativeScrollThresholdVisible,
                onSettingsToggle = viewModel::onSettingsToggle,
                onClearMediaSelection = viewModel::clearMediaSelection,
                onToggleSaveBottomSheet = viewModel::onToggleSaveBottomSheet,
                onShareMedia = viewModel::shareMedia,
                onUpdateSettings = viewModel::onUpdateSettings,
                onContinualModeChange = viewModel::onContinualModeToggle,
                onMediaTypeChange = viewModel::onMediaTypeChange,
                onTemplateSelected = viewModel::onTemplateSelected,
                onOpenModelPicker = viewModel::onOpenModelPicker,
                onStageModelSelection = viewModel::onStageModelSelection,
                onConfirmModelSelection = viewModel::onConfirmModelSelection,
                onCancelModelPicker = viewModel::onCancelModelPicker,
                onToggleMediaSelection = viewModel::toggleMediaSelection,
                onSaveSelectedMediaToAlbum = viewModel::onSaveSelectedMediaToAlbum,
                onAddAlbum = viewModel::onAddAlbum,
            ),
    )
}
