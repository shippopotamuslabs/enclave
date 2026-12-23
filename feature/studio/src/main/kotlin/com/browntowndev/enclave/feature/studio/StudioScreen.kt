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

private data class RememberStudioDockHandlersArgs(
    val uiState: StudioUiState,
    val onUpdateReferenceImage: (String?) -> Unit,
    val onMicClick: () -> Unit,
    val onGenerate: () -> Unit,
    val onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit,
    val onGenerationStart: () -> Unit,
)

@Composable
private fun rememberStudioDockHandlers(
    rememberStudioDockHandlersArgs: RememberStudioDockHandlersArgs,
): StudioDockHandlers {
    val context = LocalContext.current
    val imagePickerLauncher = rememberStudioImagePickerLauncher(rememberStudioDockHandlersArgs.onUpdateReferenceImage)
    val permissionLauncher = rememberStudioMicPermissionLauncher(context, rememberStudioDockHandlersArgs.onMicClick)

    return StudioDockHandlers(
        onReferenceImageClick = {
            handleStudioReferenceImageClick(
                mediaType = rememberStudioDockHandlersArgs.uiState.mediaType,
                hasImageEditModel = rememberStudioDockHandlersArgs.uiState.hasImageEditModel,
                hasImageToVideoModel = rememberStudioDockHandlersArgs.uiState.hasImageToVideoModel,
                imagePickerLauncher = imagePickerLauncher,
                onShowSnackbar = rememberStudioDockHandlersArgs.onShowSnackbar,
            )
        },
        onMicClick = {
            handleStudioMicClick(context, permissionLauncher, rememberStudioDockHandlersArgs.onMicClick)
        },
        onGenerateClick = {
            handleStudioGenerateClick(
                isGenerating = rememberStudioDockHandlersArgs.uiState.isGenerating,
                isContinualGenerationActive = rememberStudioDockHandlersArgs.uiState.isContinualGenerationActive,
                onGenerationStart = rememberStudioDockHandlersArgs.onGenerationStart,
                onGenerate = rememberStudioDockHandlersArgs.onGenerate,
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

private data class StudioGenerationScrollEffectArgs(
    val listState: androidx.compose.foundation.lazy.LazyListState,
    val groupedGallery: List<StudioGalleryGroup>,
    val isGenerating: Boolean,
    val activeGenerationPrompt: String?,
    val generationPlaceholderCount: Int,
    val scrollOnGenerationStart: Boolean,
    val onScrollRequestHandled: () -> Unit,
)

@Composable
private fun StudioGenerationScrollEffect(
    studioGenerationScrollEffectArgs: StudioGenerationScrollEffectArgs,
) {
    LaunchedEffect(studioGenerationScrollEffectArgs.isGenerating, studioGenerationScrollEffectArgs
        .activeGenerationPrompt, studioGenerationScrollEffectArgs.generationPlaceholderCount) {
        if (studioGenerationScrollEffectArgs.scrollOnGenerationStart && studioGenerationScrollEffectArgs.isGenerating) {
            studioGenerationScrollEffectArgs.onScrollRequestHandled()
            val scrollTargetIndex =
                computeStudioGenerationPlaceholderScrollIndex(
                    groupedGallery = studioGenerationScrollEffectArgs.groupedGallery,
                    isGenerating = studioGenerationScrollEffectArgs.isGenerating,
                    activeGenerationPrompt = studioGenerationScrollEffectArgs.activeGenerationPrompt,
                    generationPlaceholderCount = studioGenerationScrollEffectArgs.generationPlaceholderCount,
                ) ?: return@LaunchedEffect

            snapshotFlow { studioGenerationScrollEffectArgs.listState.layoutInfo.totalItemsCount }
                .first { totalCount -> totalCount > scrollTargetIndex }
            studioGenerationScrollEffectArgs.listState.animateScrollToItem(scrollTargetIndex)
        }
    }
}

private data class StudioThresholdScrollEffectArgs(
    val listState: androidx.compose.foundation.lazy.LazyListState,
    val mediaType: StudioMediaTypeUi,
    val continualMode: Boolean,
    val gallery: List<StudioMediaUi>,
    val galleryRowKeys: List<Any>,
    val onGenerativeScrollThresholdVisible: (String) -> Unit,
)

@Composable
private fun StudioThresholdScrollEffect(
    studioThresholdScrollEffectArgs: StudioThresholdScrollEffectArgs,
) {
    val latestGallery by rememberUpdatedState(studioThresholdScrollEffectArgs.gallery)
    val latestGalleryRowKeys by rememberUpdatedState(studioThresholdScrollEffectArgs.galleryRowKeys)
    LaunchedEffect(studioThresholdScrollEffectArgs.listState, studioThresholdScrollEffectArgs.mediaType, studioThresholdScrollEffectArgs
        .continualMode) {
        snapshotFlow { studioThresholdScrollEffectArgs.listState.layoutInfo }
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
                    studioThresholdScrollEffectArgs.onGenerativeScrollThresholdVisible(scrollTrigger.first)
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
