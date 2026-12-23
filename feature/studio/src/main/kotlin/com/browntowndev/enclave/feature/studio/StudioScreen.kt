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
    val optionalPackActions = actions.optionalPackActions
    val onPromptChange = actions.onPromptChange
    val onUpdateReferenceImage = actions.onUpdateReferenceImage
    val onMicClick = actions.onMicClick
    val onGenerate = actions.onGenerate
    val onClearError = actions.onClearError
    val onGenerativeScrollThresholdVisible = actions.onGenerativeScrollThresholdVisible
    val onSettingsToggle = actions.onSettingsToggle
    val onClearMediaSelection = actions.onClearMediaSelection
    val onToggleSaveBottomSheet = actions.onToggleSaveBottomSheet
    val onShareMedia = actions.onShareMedia
    val onUpdateSettings = actions.onUpdateSettings
    val onContinualModeChange = actions.onContinualModeChange
    val onMediaTypeChange = actions.onMediaTypeChange
    val onTemplateSelected = actions.onTemplateSelected
    val onOpenModelPicker = actions.onOpenModelPicker
    val onStageModelSelection = actions.onStageModelSelection
    val onConfirmModelSelection = actions.onConfirmModelSelection
    val onCancelModelPicker = actions.onCancelModelPicker
    val onToggleMediaSelection = actions.onToggleMediaSelection
    val onSaveSelectedMediaToAlbum = actions.onSaveSelectedMediaToAlbum
    val onAddAlbum = actions.onAddAlbum
    val listState = rememberLazyListState()
    val visibleGallery = remember(uiState.gallery) { uiState.gallery }
    val groupedGallery = uiState.groupedGallery
    val galleryRowKeys =
        remember(groupedGallery) {
            groupedGallery.flatMap { group ->
                group.mediaItems.chunked(GRID_COLUMNS).map(::studioGalleryRowKey)
            }
        }
    val generationPlaceholderCount = uiState.activeGenerationRemainingPlaceholderCount
    var scrollOnGenerationStart by remember { mutableStateOf(false) }
    val dockHandlers =
        rememberStudioDockHandlers(
            uiState = uiState,
            onUpdateReferenceImage = onUpdateReferenceImage,
            onMicClick = onMicClick,
            onGenerate = onGenerate,
            onShowSnackbar = onShowSnackbar,
            onGenerationStart = { scrollOnGenerationStart = true },
        )

    StudioErrorEffect(
        error = uiState.error,
        onShowSnackbar = onShowSnackbar,
        onClearError = onClearError,
    )

    StudioGenerationScrollEffect(
        listState = listState,
        groupedGallery = groupedGallery,
        isGenerating = uiState.isGenerating,
        activeGenerationPrompt = uiState.activeGenerationPrompt,
        generationPlaceholderCount = generationPlaceholderCount,
        scrollOnGenerationStart = scrollOnGenerationStart,
        onScrollRequestHandled = { scrollOnGenerationStart = false },
    )

    StudioThresholdScrollEffect(
        listState = listState,
        mediaType = uiState.mediaType,
        continualMode = uiState.continualMode,
        gallery = visibleGallery,
        galleryRowKeys = galleryRowKeys,
        onGenerativeScrollThresholdVisible = onGenerativeScrollThresholdVisible,
    )

    EnclaveTabScaffold(
        topBar = {
            StudioTopBar(
                selectedCount = uiState.selectedMediaItemIds.size,
                mediaType = uiState.mediaType,
                activeModelDisplayName = uiState.activeModelDisplayName,
                isSettingsOpen = uiState.isSettingsOpen,
                onMediaTypeClick = onSettingsToggle,
                onClearSelection = onClearMediaSelection,
                onSaveClick = onToggleSaveBottomSheet,
                onShareClick = { onShareMedia(uiState.selectedMediaItemIds) },
                onNavigateToHistory = onNavigateToHistory,
                onNavigateToGallery = onNavigateToGallery,
            )
        },
        overlayTopBar = true,
        horizontalPadding = 0.dp,
        bottomBar = {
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
                onPromptChange = onPromptChange,
                onReferenceImageClick = dockHandlers.onReferenceImageClick,
                onClearReferenceImage = { onUpdateReferenceImage(null) },
                onMicClick = dockHandlers.onMicClick,
                onGenerateClick = dockHandlers.onGenerateClick,
                onNavigateToSettings = onNavigateToSettings,
            )
        },
    ) { chrome ->
        StudioGalleryPane(
            groupedGallery = groupedGallery,
            selectedIds = uiState.selectedMediaItemIds,
            isGenerating = uiState.isGenerating,
            activeGenerationPrompt = uiState.activeGenerationPrompt,
            generationPlaceholderCount = generationPlaceholderCount,
            listState = listState,
            topPadding = chrome.top,
            isImageGenerationConfigured = uiState.isImageGenerationConfigured,
            onNavigateToSettings = onNavigateToSettings,
            optionalPackPrompt = uiState.optionalPackPrompt,
            optionalPackActions = optionalPackActions,
            onMediaClick = { id ->
                handleStudioMediaClick(
                    selectedIds = uiState.selectedMediaItemIds,
                    groupedGallery = groupedGallery,
                    id = id,
                    onToggleMediaSelection = onToggleMediaSelection,
                    onMediaClick = onMediaClick,
                )
            },
            onMediaLongClick = { id ->
                handleStudioMediaLongClick(
                    groupedGallery = groupedGallery,
                    id = id,
                    onToggleMediaSelection = onToggleMediaSelection,
                )
            },
            modifier = Modifier.weight(1f),
        )
    }

    if (uiState.isSettingsOpen) {
        StudioOptionsBottomSheet(
            state = uiState,
            onDismiss = onSettingsToggle,
            onUpdateSettings = onUpdateSettings,
            onContinualModeChange = onContinualModeChange,
            onMediaTypeChange = onMediaTypeChange,
            onTemplateSelected = onTemplateSelected,
            onOpenModelPicker = onOpenModelPicker,
            onStageModelSelection = onStageModelSelection,
            onConfirmModelSelection = onConfirmModelSelection,
            onCancelModelPicker = onCancelModelPicker,
        )
    }

    if (uiState.isSaveBottomSheetOpen) {
        MoveToAlbumBottomSheet(
            albums = uiState.albums.map { it.toAlbumSelectionItem() },
            onDismiss = onToggleSaveBottomSheet,
            onMoveToAlbum = onSaveSelectedMediaToAlbum,
            onAddAlbum = onAddAlbum,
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
