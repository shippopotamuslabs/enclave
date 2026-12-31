package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Feature route host for the Studio destination (ENC-891): binds its own
 * [MultimodalViewModel] (scoped to the Studio destination entry, as when
 * the app navigation graph bound it), forwards the parsed nav
 * primitives the graph hands it (the graph decodes the rehydrate
 * JSON strings into lists) to the ViewModel's route-argument
 * entrypoint, collects state and
 * one-shot moderation events, and renders the pure [StudioScreen] with
 * state + one [StudioActions] contract.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun StudioRoute(
    onNavigateToHistory: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    onMediaClick: (String) -> Unit,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    onNavigateToSettings: () -> Unit,
    arguments: StudioRouteArguments = StudioRouteArguments(),
    viewModel: MultimodalViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // The route forwards its navigation arguments as one value; the
    // ViewModel owns the edit / animate / idle-clear decision they
    // imply (ENC-1047).
    LaunchedEffect(arguments) {
        viewModel.onStudioRouteArguments(arguments)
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
        onNavigateToLibrary = onNavigateToLibrary,
        onMediaClick = onMediaClick,
        onShowSnackbar = onShowSnackbar,
        onNavigateToSettings = onNavigateToSettings,
        actions =
            StudioActions(
                optionalPackActions = viewModel.optionalPackActions,
                onPromptChange = viewModel.promptSettingsActions::onPromptChange,
                onUpdateReferenceImage = viewModel.promptSettingsActions::onUpdateReferenceImage,
                onMicClick = viewModel.promptSettingsActions::onMicClick,
                onGenerate = viewModel::generate,
                onClearError = viewModel::clearError,
                onGenerativeScrollThresholdVisible = viewModel::onGenerativeScrollThresholdVisible,
                onSettingsToggle = viewModel.promptSettingsActions::onSettingsToggle,
                onClearMediaSelection = viewModel::clearMediaSelection,
                onToggleSaveBottomSheet = viewModel.mediaAlbumActions::onToggleSaveBottomSheet,
                onShareMedia = viewModel.mediaAlbumActions::shareMedia,
                onUpdateSettings = viewModel.promptSettingsActions::onUpdateSettings,
                onContinualModeChange = viewModel.promptSettingsActions::onContinualModeToggle,
                onMediaTypeChange = viewModel.promptSettingsActions::onMediaTypeChange,
                onTemplateSelected = viewModel.promptSettingsActions::onTemplateSelected,
                onOpenModelPicker = viewModel.promptSettingsActions::onOpenModelPicker,
                onStageModelSelection = viewModel.promptSettingsActions::onStageModelSelection,
                onConfirmModelSelection = viewModel.mediaAlbumActions::onConfirmModelSelection,
                onCancelModelPicker = viewModel.mediaAlbumActions::onCancelModelPicker,
                onToggleMediaSelection = viewModel.mediaAlbumActions::toggleMediaSelection,
                onSaveSelectedMediaToAlbum = viewModel::onSaveSelectedMediaToAlbum,
                onAddAlbum = viewModel.mediaAlbumActions::onAddAlbum,
            ),
    )
}
