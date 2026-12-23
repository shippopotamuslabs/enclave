@file:OptIn(ExperimentalStdlibApi::class)

package com.browntowndev.enclave.feature.studio

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.studio.components.StudioOptionsBottomSheet
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.ExperimentalStdlibApi

/**
 * Pure Studio UI (ENC-891): receives state + callbacks from
 * `StudioRoute`, which owns the [MultimodalViewModel] binding.
 */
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
            uiState = uiState,
            onUpdateReferenceImage = actions.onUpdateReferenceImage,
            onMicClick = actions.onMicClick,
            onGenerate = actions.onGenerate,
            onShowSnackbar = onShowSnackbar,
            onGenerationStart = { scrollOnGenerationStart = true },
        )

    StudioEffectsHost(
        uiState = uiState,
        actions = actions,
        listState = listState,
        galleryDerived = galleryDerived,
        scrollOnGenerationStart = scrollOnGenerationStart,
        onScrollRequestHandled = { scrollOnGenerationStart = false },
        onShowSnackbar = onShowSnackbar,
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
            uiState = uiState,
            actions = actions,
            galleryDerived = galleryDerived,
            listState = listState,
            topPadding = chrome.top,
            onNavigateToSettings = onNavigateToSettings,
            onMediaClick = onMediaClick,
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

@Composable
private fun StudioEffectsHost(
    uiState: StudioUiState,
    actions: StudioActions,
    listState: androidx.compose.foundation.lazy.LazyListState,
    galleryDerived: StudioGalleryDerived,
    scrollOnGenerationStart: Boolean,
    onScrollRequestHandled: () -> Unit,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
) {
    StudioErrorEffect(
        error = uiState.error,
        onShowSnackbar = onShowSnackbar,
        onClearError = actions.onClearError,
    )
    StudioGenerationScrollEffect(
        listState = listState,
        groupedGallery = galleryDerived.groupedGallery,
        isGenerating = uiState.isGenerating,
        activeGenerationPrompt = uiState.activeGenerationPrompt,
        generationPlaceholderCount = uiState.activeGenerationRemainingPlaceholderCount,
        scrollOnGenerationStart = scrollOnGenerationStart,
        onScrollRequestHandled = onScrollRequestHandled,
    )
    StudioThresholdScrollEffect(
        listState = listState,
        mediaType = uiState.mediaType,
        continualMode = uiState.continualMode,
        gallery = galleryDerived.visibleGallery,
        galleryRowKeys = galleryDerived.galleryRowKeys,
        onGenerativeScrollThresholdVisible = actions.onGenerativeScrollThresholdVisible,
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

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.StudioGalleryPaneHost(
    uiState: StudioUiState,
    actions: StudioActions,
    galleryDerived: StudioGalleryDerived,
    listState: androidx.compose.foundation.lazy.LazyListState,
    topPadding: androidx.compose.ui.unit.Dp,
    onNavigateToSettings: () -> Unit,
    onMediaClick: (String) -> Unit,
) {
    StudioGalleryPane(
        groupedGallery = galleryDerived.groupedGallery,
        selectedIds = uiState.selectedMediaItemIds,
        isGenerating = uiState.isGenerating,
        activeGenerationPrompt = uiState.activeGenerationPrompt,
        generationPlaceholderCount = uiState.activeGenerationRemainingPlaceholderCount,
        listState = listState,
        topPadding = topPadding,
        isImageGenerationConfigured = uiState.isImageGenerationConfigured,
        onNavigateToSettings = onNavigateToSettings,
        optionalPackPrompt = uiState.optionalPackPrompt,
        optionalPackActions = actions.optionalPackActions,
        onMediaClick = { id ->
            handleStudioMediaClick(
                selectedIds = uiState.selectedMediaItemIds,
                groupedGallery = galleryDerived.groupedGallery,
                id = id,
                onToggleMediaSelection = actions.onToggleMediaSelection,
                onMediaClick = onMediaClick,
            )
        },
        onMediaLongClick = { id ->
            handleStudioMediaLongClick(
                groupedGallery = galleryDerived.groupedGallery,
                id = id,
                onToggleMediaSelection = actions.onToggleMediaSelection,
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

private fun referenceImageClickEnabled(
    mediaType: StudioMediaTypeUi,
    hasImageEditModel: Boolean,
    hasImageToVideoModel: Boolean,
): Boolean =
    when (mediaType) {
        StudioMediaTypeUi.IMAGE -> hasImageEditModel
        StudioMediaTypeUi.VIDEO -> hasImageToVideoModel
        else -> false
    }

private fun referenceImageUnavailableMessage(mediaType: StudioMediaTypeUi): String =
    when (mediaType) {
        StudioMediaTypeUi.IMAGE -> STUDIO_REFERENCE_IMAGE_EDIT_UNAVAILABLE
        StudioMediaTypeUi.VIDEO -> STUDIO_REFERENCE_I2V_UNAVAILABLE
        else -> ""
    }

private class StudioDockHandlers(
    val onReferenceImageClick: () -> Unit,
    val onMicClick: () -> Unit,
    val onGenerateClick: () -> Unit,
)

@Composable
private fun rememberStudioImagePickerLauncher(
    onUpdateReferenceImage: (String?) -> Unit,
): androidx.activity.compose.ManagedActivityResultLauncher<String, android.net.Uri?> =
    rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        uri?.let { onUpdateReferenceImage(it.toString()) }
    }

@Composable
private fun rememberStudioMicPermissionLauncher(
    context: android.content.Context,
    onMicClick: () -> Unit,
): androidx.activity.compose.ManagedActivityResultLauncher<String, Boolean> =
    rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        handleStudioMicPermissionResult(isGranted, context, onMicClick)
    }

private fun handleStudioMicPermissionResult(
    isGranted: Boolean,
    context: android.content.Context,
    onMicClick: () -> Unit,
) {
    if (isGranted) {
        onMicClick()
    } else {
        Toast.makeText(context, "Microphone permission is required for speech-to-text", Toast.LENGTH_SHORT).show()
    }
}

private fun handleStudioReferenceImageClick(
    mediaType: StudioMediaTypeUi,
    hasImageEditModel: Boolean,
    hasImageToVideoModel: Boolean,
    imagePickerLauncher: androidx.activity.compose.ManagedActivityResultLauncher<String, android.net.Uri?>,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
) {
    if (referenceImageClickEnabled(mediaType, hasImageEditModel, hasImageToVideoModel)) {
        imagePickerLauncher.launch("image/*")
    } else {
        val message = referenceImageUnavailableMessage(mediaType)
        if (message.isNotEmpty()) {
            onShowSnackbar(message, "DISMISS", null)
        }
    }
}

private fun handleStudioMicClick(
    context: android.content.Context,
    permissionLauncher: androidx.activity.compose.ManagedActivityResultLauncher<String, Boolean>,
    onMicClick: () -> Unit,
) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
        onMicClick()
    } else {
        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
}

private fun handleStudioGenerateClick(
    isGenerating: Boolean,
    isContinualGenerationActive: Boolean,
    onGenerationStart: () -> Unit,
    onGenerate: () -> Unit,
) {
    if (!isGenerating && !isContinualGenerationActive) {
        onGenerationStart()
    }
    onGenerate()
}

@Composable
private fun rememberStudioDockHandlers(
    uiState: StudioUiState,
    onUpdateReferenceImage: (String?) -> Unit,
    onMicClick: () -> Unit,
    onGenerate: () -> Unit,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    onGenerationStart: () -> Unit,
): StudioDockHandlers {
    val context = LocalContext.current
    val imagePickerLauncher = rememberStudioImagePickerLauncher(onUpdateReferenceImage)
    val permissionLauncher = rememberStudioMicPermissionLauncher(context, onMicClick)

    return StudioDockHandlers(
        onReferenceImageClick = {
            handleStudioReferenceImageClick(
                mediaType = uiState.mediaType,
                hasImageEditModel = uiState.hasImageEditModel,
                hasImageToVideoModel = uiState.hasImageToVideoModel,
                imagePickerLauncher = imagePickerLauncher,
                onShowSnackbar = onShowSnackbar,
            )
        },
        onMicClick = {
            handleStudioMicClick(context, permissionLauncher, onMicClick)
        },
        onGenerateClick = {
            handleStudioGenerateClick(
                isGenerating = uiState.isGenerating,
                isContinualGenerationActive = uiState.isContinualGenerationActive,
                onGenerationStart = onGenerationStart,
                onGenerate = onGenerate,
            )
        },
    )
}

@Composable
private fun StudioErrorEffect(
    error: String?,
    onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    onClearError: () -> Unit,
) {
    LaunchedEffect(error) {
        error?.let {
            onShowSnackbar(it, null, null)
            onClearError()
        }
    }
}

@Composable
private fun StudioGenerationScrollEffect(
    listState: androidx.compose.foundation.lazy.LazyListState,
    groupedGallery: List<StudioGalleryGroup>,
    isGenerating: Boolean,
    activeGenerationPrompt: String?,
    generationPlaceholderCount: Int,
    scrollOnGenerationStart: Boolean,
    onScrollRequestHandled: () -> Unit,
) {
    LaunchedEffect(isGenerating, activeGenerationPrompt, generationPlaceholderCount) {
        if (scrollOnGenerationStart && isGenerating) {
            onScrollRequestHandled()
            val scrollTargetIndex =
                computeStudioGenerationPlaceholderScrollIndex(
                    groupedGallery = groupedGallery,
                    isGenerating = isGenerating,
                    activeGenerationPrompt = activeGenerationPrompt,
                    generationPlaceholderCount = generationPlaceholderCount,
                ) ?: return@LaunchedEffect

            snapshotFlow { listState.layoutInfo.totalItemsCount }
                .first { totalCount -> totalCount > scrollTargetIndex }
            listState.animateScrollToItem(scrollTargetIndex)
        }
    }
}

@Composable
private fun StudioThresholdScrollEffect(
    listState: androidx.compose.foundation.lazy.LazyListState,
    mediaType: StudioMediaTypeUi,
    continualMode: Boolean,
    gallery: List<StudioMediaUi>,
    galleryRowKeys: List<Any>,
    onGenerativeScrollThresholdVisible: (String) -> Unit,
) {
    val latestGallery by rememberUpdatedState(gallery)
    val latestGalleryRowKeys by rememberUpdatedState(galleryRowKeys)
    LaunchedEffect(listState, mediaType, continualMode) {
        snapshotFlow { listState.layoutInfo }
            .map { layoutInfo ->
                val visibleKeys = layoutInfo.visibleItemsInfo.map { it.key }
                val isNearBottom =
                    isGenerativeScrollThresholdVisible(
                        galleryRowKeys = latestGalleryRowKeys,
                        visibleItemKeys = visibleKeys,
                    )

                if (isNearBottom && latestGallery.isNotEmpty()) {
                    latestGallery.last().id to latestGallery.size
                } else {
                    null
                }
            }.distinctUntilChanged()
            .collect { scrollTrigger ->
                if (scrollTrigger != null) {
                    onGenerativeScrollThresholdVisible(scrollTrigger.first)
                }
            }
    }
}

@Composable
internal fun StudioTopBar(
    selectedCount: Int,
    mediaType: StudioMediaTypeUi,
    activeModelDisplayName: String?,
    isSettingsOpen: Boolean,
    onMediaTypeClick: () -> Unit,
    onClearSelection: () -> Unit,
    onSaveClick: () -> Unit,
    onShareClick: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToGallery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveAppBarChrome(modifier = modifier) {
        StudioTopBarLeading(
            selectedCount = selectedCount,
            onClearSelection = onClearSelection,
            onNavigateToHistory = onNavigateToHistory,
        )
        StudioTopBarTitle(
            selectedCount = selectedCount,
            mediaType = mediaType,
            activeModelDisplayName = activeModelDisplayName,
            isSettingsOpen = isSettingsOpen,
            onMediaTypeClick = onMediaTypeClick,
        )
        StudioTopBarActions(
            selectedCount = selectedCount,
            onShareClick = onShareClick,
            onSaveClick = onSaveClick,
            onNavigateToGallery = onNavigateToGallery,
        )
    }
}

@Composable
private fun StudioTopBarLeading(
    selectedCount: Int,
    onClearSelection: () -> Unit,
    onNavigateToHistory: () -> Unit,
) {
    if (selectedCount > 0) {
        EnclaveIconButton(
            onClick = onClearSelection,
            icon = Icons.Default.Close,
            contentDescription = "Clear selection",
        )
    } else {
        EnclaveIconButton(
            onClick = onNavigateToHistory,
            icon = Icons.Default.Menu,
            contentDescription = "Open history",
        )
    }
}

@Composable
private fun RowScope.StudioTopBarTitle(
    selectedCount: Int,
    mediaType: StudioMediaTypeUi,
    activeModelDisplayName: String?,
    isSettingsOpen: Boolean,
    onMediaTypeClick: () -> Unit,
) {
    Box(
        modifier =
            if (selectedCount > 0) {
                Modifier.weight(1f)
            } else {
                Modifier
                    .weight(1f)
                    .clickable(onClick = onMediaTypeClick)
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selectedCount > 0) {
            Text(
                text = "$selectedCount Selected",
                style = EnclaveThemeAccessor.spec.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        } else {
            StudioTopBarMediaTypeTitle(
                mediaType = mediaType,
                activeModelDisplayName = activeModelDisplayName,
                isSettingsOpen = isSettingsOpen,
            )
        }
    }
}

@Composable
private fun StudioTopBarMediaTypeTitle(
    mediaType: StudioMediaTypeUi,
    activeModelDisplayName: String?,
    isSettingsOpen: Boolean,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isSettingsOpen) 180f else 0f,
        label = "studioTopBarMediaTypeChevron",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = mediaType.displayName,
                style = EnclaveThemeAccessor.spec.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "Change media type",
                tint = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
            )
        }
        activeModelDisplayName?.takeIf { it.isNotBlank() }?.let { modelName ->
            Text(
                text = modelName,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
private fun StudioTopBarActions(
    selectedCount: Int,
    onShareClick: () -> Unit,
    onSaveClick: () -> Unit,
    onNavigateToGallery: () -> Unit,
) {
    if (selectedCount > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
            EnclaveIconButton(
                onClick = onShareClick,
                icon = Icons.Default.Share,
                contentDescription = "Share selected items",
            )
            EnclaveIconButton(
                onClick = onSaveClick,
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                contentDescription = "Save to album",
            )
        }
    } else {
        EnclaveIconButton(
            onClick = onNavigateToGallery,
            icon = Icons.Default.PhotoLibrary,
            contentDescription = "Open gallery",
        )
    }
}

internal fun isGenerativeScrollThresholdVisible(
    galleryRowKeys: List<Any>,
    visibleItemKeys: List<Any>,
): Boolean {
    if (galleryRowKeys.size < 2) {
        return false
    }

    val rowIndexByKey = galleryRowKeys.withIndex().associate { it.value to it.index }
    val triggerRowIndex = galleryRowKeys.lastIndex - 1
    val visibleGalleryRowIndexes =
        visibleItemKeys.mapNotNull { visibleKey ->
            rowIndexByKey[visibleKey]
        }

    return visibleGalleryRowIndexes.any { index -> index >= triggerRowIndex }
}
