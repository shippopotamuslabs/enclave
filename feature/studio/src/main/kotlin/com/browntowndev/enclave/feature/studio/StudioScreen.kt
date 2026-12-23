@file:OptIn(ExperimentalStdlibApi::class)

package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet
import com.browntowndev.enclave.feature.studio.components.StudioOptionsBottomSheet
import kotlinx.coroutines.flow.map
import kotlin.ExperimentalStdlibApi

/**
 * Pure Studio UI (ENC-891): receives state + callbacks from
 * `StudioRoute`, which owns the [MultimodalViewModel] binding.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (LongMethod, 60 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongParameterList", "LongMethod")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StudioScreen(
    uiState: StudioUiState,
    onNavigateToHistory: () -> Unit,
    onNavigateToGallery: () -> Unit,
    onMediaClick: (String) -> Unit,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    onNavigateToSettings: () -> Unit,
    actions: StudioActions,
) {
    val listState = rememberLazyListState()
    val galleryDerived = rememberStudioGalleryDerived(uiState)
    var scrollOnGenerationStart by remember { mutableStateOf(false) }
    val dockHandlers =
        rememberStudioDockHandlers(
            rememberStudioDockHandlersArgs = RememberStudioDockHandlersArgs(
                uiState = uiState,
                onUpdateReferenceImage = actions.onUpdateReferenceImage,
                onMicClick = actions.onMicClick,
                onGenerate = actions.onGenerate,
                onShowSnackbar = onShowSnackbar,
                onGenerationStart = { scrollOnGenerationStart = true },
            ),
        )

    StudioEffectsHost(
        studioEffectsHostArgs = StudioEffectsHostArgs(
            uiState = uiState,
            actions = actions,
            listState = listState,
            galleryDerived = galleryDerived,
            scrollOnGenerationStart = scrollOnGenerationStart,
            onScrollRequestHandled = { scrollOnGenerationStart = false },
            onShowSnackbar = onShowSnackbar,
        ),
    )

    EnclaveTabScaffold(
        topBar = {
            StudioTopBarHost(
                uiState = uiState,
                actions = actions,
                onNavigateToHistory = onNavigateToHistory,
                onNavigateToGallery = onNavigateToGallery,
            )
        },
        overlayTopBar = true,
        horizontalPadding = 0.dp,
        bottomBar = {
            StudioDockHost(
                uiState = uiState,
                actions = actions,
                dockHandlers = dockHandlers,
                onNavigateToSettings = onNavigateToSettings,
            )
        },
    ) { chrome ->
        StudioGalleryPaneHost(
            studioGalleryPaneHostArgs = StudioGalleryPaneHostArgs(
                uiState = uiState,
                actions = actions,
                galleryDerived = galleryDerived,
                listState = listState,
                topPadding = chrome.top,
                onNavigateToSettings = onNavigateToSettings,
                onMediaClick = onMediaClick,
            ),
        )
    }

    StudioSheetsHost(uiState = uiState, actions = actions)
}

private data class StudioGalleryDerived(
    val groupedGallery: List<StudioGalleryGroup>,
    val visibleGallery: List<StudioMediaUi>,
    val galleryRowKeys: List<Any>,
)

@Composable
private fun rememberStudioGalleryDerived(uiState: StudioUiState): StudioGalleryDerived {
    val visibleGallery = remember(uiState.gallery) { uiState.gallery }
    val groupedGallery = uiState.groupedGallery
    val galleryRowKeys =
        remember(groupedGallery) {
            groupedGallery.flatMap { group ->
                group.mediaItems.chunked(GRID_COLUMNS).map(::studioGalleryRowKey)
            }
        }
    return StudioGalleryDerived(
        groupedGallery = groupedGallery,
        visibleGallery = visibleGallery,
        galleryRowKeys = galleryRowKeys,
    )
}

private data class StudioEffectsHostArgs(
    val uiState: StudioUiState,
    val actions: StudioActions,
    val listState: androidx.compose.foundation.lazy.LazyListState,
    val galleryDerived: StudioGalleryDerived,
    val scrollOnGenerationStart: Boolean,
    val onScrollRequestHandled: () -> Unit,
    val onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
)

@Composable
private fun StudioEffectsHost(
    studioEffectsHostArgs: StudioEffectsHostArgs,
) {
    StudioErrorEffect(
        error = studioEffectsHostArgs.uiState.error,
        onShowSnackbar = studioEffectsHostArgs.onShowSnackbar,
        onClearError = studioEffectsHostArgs.actions.onClearError,
    )
    StudioGenerationScrollEffect(
        studioGenerationScrollEffectArgs = StudioGenerationScrollEffectArgs(
            listState = studioEffectsHostArgs.listState,
            groupedGallery = studioEffectsHostArgs.galleryDerived.groupedGallery,
            isGenerating = studioEffectsHostArgs.uiState.isGenerating,
            activeGenerationPrompt = studioEffectsHostArgs.uiState.activeGenerationPrompt,
            generationPlaceholderCount = studioEffectsHostArgs.uiState.activeGenerationRemainingPlaceholderCount,
            scrollOnGenerationStart = studioEffectsHostArgs.scrollOnGenerationStart,
            onScrollRequestHandled = studioEffectsHostArgs.onScrollRequestHandled,
        ),
    )
    StudioThresholdScrollEffect(
        studioThresholdScrollEffectArgs = StudioThresholdScrollEffectArgs(
            listState = studioEffectsHostArgs.listState,
            mediaType = studioEffectsHostArgs.uiState.mediaType,
            continualMode = studioEffectsHostArgs.uiState.continualMode,
            gallery = studioEffectsHostArgs.galleryDerived.visibleGallery,
            galleryRowKeys = studioEffectsHostArgs.galleryDerived.galleryRowKeys,
            onGenerativeScrollThresholdVisible = studioEffectsHostArgs.actions.onGenerativeScrollThresholdVisible,
        ),
    )
}

@Composable
private fun StudioTopBarHost(
    uiState: StudioUiState,
    actions: StudioActions,
    onNavigateToHistory: () -> Unit,
    onNavigateToGallery: () -> Unit,
) {
    StudioTopBar(
        selectedCount = uiState.selectedMediaItemIds.size,
        mediaType = uiState.mediaType,
        activeModelDisplayName = uiState.activeModelDisplayName,
        isSettingsOpen = uiState.isSettingsOpen,
        onMediaTypeClick = actions.onSettingsToggle,
        onClearSelection = actions.onClearMediaSelection,
        onSaveClick = actions.onToggleSaveBottomSheet,
        onShareClick = { actions.onShareMedia(uiState.selectedMediaItemIds) },
        onNavigateToHistory = onNavigateToHistory,
        onNavigateToGallery = onNavigateToGallery,
    )
}

@Composable
private fun StudioDockHost(
    uiState: StudioUiState,
    actions: StudioActions,
    dockHandlers: StudioDockHandlers,
    onNavigateToSettings: () -> Unit,
) {
    StudioInputDock(
        prompt = uiState.prompt,
        speechState = uiState.speechState,
        mediaType = uiState.mediaType,
        referenceImageUri = uiState.settings.referenceImageUriOrNull,
        referenceMediaType = uiState.referenceMediaType,
        isGenerating = uiState.isGenerating,
        isContinualGenerationActive = uiState.isContinualGenerationActive,
        hasImageEditModel = uiState.hasImageEditModel,
        hasImageToVideoModel = uiState.hasImageToVideoModel,
        isImageGenerationConfigured = uiState.isImageGenerationConfigured,
        onPromptChange = actions.onPromptChange,
        onReferenceImageClick = dockHandlers.onReferenceImageClick,
        onClearReferenceImage = { actions.onUpdateReferenceImage(null) },
        onMicClick = dockHandlers.onMicClick,
        onGenerateClick = dockHandlers.onGenerateClick,
        onNavigateToSettings = onNavigateToSettings,
    )
}

private data class StudioGalleryPaneHostArgs(
    val uiState: StudioUiState,
    val actions: StudioActions,
    val galleryDerived: StudioGalleryDerived,
    val listState: androidx.compose.foundation.lazy.LazyListState,
    val topPadding: androidx.compose.ui.unit.Dp,
    val onNavigateToSettings: () -> Unit,
    val onMediaClick: (String) -> Unit,
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.StudioGalleryPaneHost(
    studioGalleryPaneHostArgs: StudioGalleryPaneHostArgs,
) {
    StudioGalleryPane(
        groupedGallery = studioGalleryPaneHostArgs.galleryDerived.groupedGallery,
        selectedIds = studioGalleryPaneHostArgs.uiState.selectedMediaItemIds,
        isGenerating = studioGalleryPaneHostArgs.uiState.isGenerating,
        activeGenerationPrompt = studioGalleryPaneHostArgs.uiState.activeGenerationPrompt,
        generationPlaceholderCount = studioGalleryPaneHostArgs.uiState.activeGenerationRemainingPlaceholderCount,
        listState = studioGalleryPaneHostArgs.listState,
        topPadding = studioGalleryPaneHostArgs.topPadding,
        isImageGenerationConfigured = studioGalleryPaneHostArgs.uiState.isImageGenerationConfigured,
        onNavigateToSettings = studioGalleryPaneHostArgs.onNavigateToSettings,
        optionalPackPrompt = studioGalleryPaneHostArgs.uiState.optionalPackPrompt,
        optionalPackActions = studioGalleryPaneHostArgs.actions.optionalPackActions,
        onMediaClick = { id ->
            handleStudioMediaClick(
                selectedIds = studioGalleryPaneHostArgs.uiState.selectedMediaItemIds,
                groupedGallery = studioGalleryPaneHostArgs.galleryDerived.groupedGallery,
                id = id,
                onToggleMediaSelection = studioGalleryPaneHostArgs.actions.onToggleMediaSelection,
                onMediaClick = studioGalleryPaneHostArgs.onMediaClick,
            )
        },
        onMediaLongClick = { id ->
            handleStudioMediaLongClick(
                groupedGallery = studioGalleryPaneHostArgs.galleryDerived.groupedGallery,
                id = id,
                onToggleMediaSelection = studioGalleryPaneHostArgs.actions.onToggleMediaSelection,
            )
        },
        modifier = Modifier.weight(1f),
    )
}

@Composable
private fun StudioSheetsHost(
    uiState: StudioUiState,
    actions: StudioActions,
) {
    if (uiState.isSettingsOpen) {
        StudioOptionsBottomSheet(
            state = uiState,
            onDismiss = actions.onSettingsToggle,
            onUpdateSettings = actions.onUpdateSettings,
            onContinualModeChange = actions.onContinualModeChange,
            onMediaTypeChange = actions.onMediaTypeChange,
            onTemplateSelected = actions.onTemplateSelected,
            onOpenModelPicker = actions.onOpenModelPicker,
            onStageModelSelection = actions.onStageModelSelection,
            onConfirmModelSelection = actions.onConfirmModelSelection,
            onCancelModelPicker = actions.onCancelModelPicker,
        )
    }
    if (uiState.isSaveBottomSheetOpen) {
        MoveToAlbumBottomSheet(
            albums = uiState.albums.map { it.toAlbumSelectionItem() },
            onDismiss = actions.onToggleSaveBottomSheet,
            onMoveToAlbum = actions.onSaveSelectedMediaToAlbum,
            onAddAlbum = actions.onAddAlbum,
        )
    }
}

private fun findStudioMedia(
    groupedGallery: List<StudioGalleryGroup>,
    id: String,
): StudioMediaUi? = groupedGallery.flatMap { it.mediaItems }.find { it.id == id }

private fun handleStudioMediaClick(
    selectedIds: Set<String>,
    groupedGallery: List<StudioGalleryGroup>,
    id: String,
    onToggleMediaSelection: (String) -> Unit,
    onMediaClick: (String) -> Unit,
) {
    if (selectedIds.isNotEmpty()) {
        if (findStudioMedia(groupedGallery, id)?.albumId == null) {
            onToggleMediaSelection(id)
        }
    } else {
        onMediaClick(id)
    }
}

private fun handleStudioMediaLongClick(
    groupedGallery: List<StudioGalleryGroup>,
    id: String,
    onToggleMediaSelection: (String) -> Unit,
) {
    if (findStudioMedia(groupedGallery, id)?.albumId == null) {
        onToggleMediaSelection(id)
    }
}

internal class StudioDockHandlers(
    val onReferenceImageClick: () -> Unit,
    val onMicClick: () -> Unit,
    val onGenerateClick: () -> Unit,
)

internal data class RememberStudioDockHandlersArgs(
    val uiState: StudioUiState,
    val onUpdateReferenceImage: (String?) -> Unit,
    val onMicClick: () -> Unit,
    val onGenerate: () -> Unit,
    val onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    val onGenerationStart: () -> Unit,
)

internal data class StudioGenerationScrollEffectArgs(
    val listState: androidx.compose.foundation.lazy.LazyListState,
    val groupedGallery: List<StudioGalleryGroup>,
    val isGenerating: Boolean,
    val activeGenerationPrompt: String?,
    val generationPlaceholderCount: Int,
    val scrollOnGenerationStart: Boolean,
    val onScrollRequestHandled: () -> Unit,
)

internal data class StudioThresholdScrollEffectArgs(
    val listState: androidx.compose.foundation.lazy.LazyListState,
    val mediaType: StudioMediaTypeUi,
    val continualMode: Boolean,
    val gallery: List<StudioMediaUi>,
    val galleryRowKeys: List<Any>,
    val onGenerativeScrollThresholdVisible: (String) -> Unit,
)
