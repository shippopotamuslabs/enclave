package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Feature route host for the Studio destination (ENC-891): receives the
 * [MultimodalViewModel] bound by the app navigation graph, collects its
 * state and one-shot moderation events, and renders the pure
 * [StudioScreen] with state + callbacks.
 */
@Composable
fun StudioRoute(
    viewModel: MultimodalViewModel,
    onNavigateToHistory: () -> Unit,
    onNavigateToGallery: () -> Unit,
    onMediaClick: (String) -> Unit,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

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
    )
}
