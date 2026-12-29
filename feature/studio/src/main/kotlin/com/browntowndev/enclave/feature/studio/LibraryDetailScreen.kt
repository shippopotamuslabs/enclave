package com.browntowndev.enclave.feature.studio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.FullscreenMediaAction
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsOverlay
import com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold
import com.browntowndev.enclave.core.ui.component.FullscreenMediaPagerContent
import com.browntowndev.enclave.core.ui.component.FullscreenMediaViewer
import com.browntowndev.enclave.core.ui.component.sheet.CustomAnimationPromptPane
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet

// ENC-943 (LongParameterList, 19 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList", "LongMethod")
@Composable
fun LibraryDetailScreen(
    albumId: String,
    assetId: String,
    albums: List<LibraryAlbumUi>,
    onNavigateBack: () -> Unit,
    onShareMedia: (String) -> Unit,
    onSendToStudio: (String, String, String?) -> Unit,
    onDeleteMedia: (String) -> Unit,
    onMoveMedia: (assetId: String, targetAlbumId: String) -> Unit,
    onAddAlbum: (String) -> Unit,
    onSaveMedia: (StudioMediaUi) -> Unit,
    hasImageToVideoModel: Boolean = false,
    documentPreview: LibraryDocumentPreviewUi? = null,
    documentViewer: LibraryDocumentViewerUiState? = null,
    onOpenInLibrary: () -> Unit = onNavigateBack,
    onShareDocument: () -> Unit = {},
    onTogglePinnedToHistory: () -> Unit = {},
    onDocumentStateChanged: (String) -> Unit = {},
    onDocumentPdfPageRequested: (Int) -> Unit = {},
    onConsumeDocumentSnackbar: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val album = rememberLibraryAlbum(albums = albums, albumId = albumId, assetId = assetId)
    val assets = album?.items ?: emptyList()
    val initialIndex = rememberLibraryInitialIndex(assets = assets, assetId = assetId)
    var showCustomPromptInput by remember { mutableStateOf(false) }
    var pendingMoveAssetId by remember { mutableStateOf<String?>(null) }
    if (assets.isEmpty() && documentViewer != null) {
        // Fullscreen document viewer (ENC-1088): living HTML, paged PDF, or
        // the static preview tile for other document types.
        LibraryDocumentViewerContent(
            state = documentViewer,
            preview = documentPreview,
            navigationActions =
                LibraryDocumentViewerNavigationActions(
                    onNavigateBack = onNavigateBack,
                    onOpenInLibrary = onOpenInLibrary,
                    onShare = onShareDocument,
                    onDelete = { onDeleteMedia(assetId) },
                ),
            viewerActions =
                LibraryDocumentViewerActions(
                    onTogglePinnedToHistory = onTogglePinnedToHistory,
                    onStateChanged = onDocumentStateChanged,
                    onPdfPageRequested = onDocumentPdfPageRequested,
                    onConsumeSnackbar = onConsumeDocumentSnackbar,
                ),
            modifier = modifier,
        )
        return
    }

    val detailCallbacks =
        LibraryDetailCallbacks(
            onSendToStudio = onSendToStudio,
            onSaveMedia = onSaveMedia,
            onShareMedia = onShareMedia,
            onDeleteMedia = onDeleteMedia,
        )

    FullscreenMediaDetailScaffold(
        modifier = modifier,
        onClose = onNavigateBack,
        hasContent = assets.isNotEmpty() || documentPreview != null,
    ) { padding ->
        if (assets.isEmpty()) {
            // Chat deep-link to a document before the ENC-1088 viewer state
            // arrives: static preview from ENC-1089.
            documentPreview?.let { preview ->
                LibraryDocumentPreviewContent(
                    preview = preview,
                    modifier = Modifier.padding(padding),
                )
            }
        } else {
        val pagerState = rememberLibraryDetailPagerState(initialIndex = initialIndex, assets = assets)

        BackHandler(enabled = showCustomPromptInput) {
            showCustomPromptInput = false
        }

        FullscreenMediaPagerContent(
            pagerState = pagerState,
            modifier = Modifier.padding(padding),
            pageContent = { page -> LibraryDetailPageContent(asset = assets[page]) },
            pageActionsOverlay = { page, overlayModifier ->
                LibraryDetailActionsOverlay(
                    LibraryDetailActionsOverlayArgs(
                        asset = assets[page],
                        overlayModifier = overlayModifier,
                        hasImageToVideoModel = hasImageToVideoModel,
                        callbacks = detailCallbacks,
                        onAnimate = { showCustomPromptInput = true },
                        onMove = { pendingMoveAssetId = it },
                    ),
                )
            },
            floatingBottomContent = {
                LibraryDetailFloatingContent(
                    visible = showCustomPromptInput,
                    pagerState = pagerState,
                    assets = assets,
                    onSendToStudio = onSendToStudio,
                    onClose = { showCustomPromptInput = false },
                )
            },
        )

            LibraryDetailMoveSheet(
                moveAssetId = pendingMoveAssetId,
                albums = albums,
                onDismiss = { pendingMoveAssetId = null },
                onMoveMedia = onMoveMedia,
                onAddAlbum = onAddAlbum,
            )
        }
    }
}

private class LibraryDetailCallbacks(
    val onSendToStudio: (String, String, String?) -> Unit,
    val onSaveMedia: (StudioMediaUi) -> Unit,
    val onShareMedia: (String) -> Unit,
    val onDeleteMedia: (String) -> Unit,
)

@Composable
private fun rememberLibraryAlbum(
    albums: List<LibraryAlbumUi>,
    albumId: String,
    assetId: String,
): LibraryAlbumUi? =
    remember(albums, albumId, assetId) {
        // Chat deep-links carry no album (ENC-1089): resolve by asset instead.
        albums.find { it.id == albumId }
            ?: albums.find { album -> album.items.any { item -> item.id == assetId } }
    }

@Composable
private fun rememberLibraryInitialIndex(
    assets: List<StudioMediaUi>,
    assetId: String,
): Int =
    remember(assets, assetId) {
        assets.indexOfFirst { it.id == assetId }.coerceAtLeast(0)
    }

@Composable
private fun rememberLibraryDetailPagerState(
    initialIndex: Int,
    assets: List<StudioMediaUi>,
): androidx.compose.foundation.pager.PagerState =
    rememberPagerState(
        initialPage = initialIndex,
        pageCount = { assets.size },
    )

@Composable
private fun LibraryDetailPageContent(asset: StudioMediaUi) {
    FullscreenMediaViewer(
        localUri = asset.bestUri?.toString() ?: "",
        mediaType = asset.mediaType,
        contentDescription = asset.prompt,
        modifier = Modifier.fillMaxSize(),
    )
}

private data class LibraryDetailActionsOverlayArgs(
    val asset: StudioMediaUi,
    val overlayModifier: Modifier,
    val hasImageToVideoModel: Boolean,
    val callbacks: LibraryDetailCallbacks,
    val onAnimate: () -> Unit,
    val onMove: (String) -> Unit,
)

@Composable
private fun LibraryDetailActionsOverlay(
    libraryDetailActionsOverlayArgs: LibraryDetailActionsOverlayArgs,
) {
    FullscreenMediaActionsOverlay(
        prompt = libraryDetailActionsOverlayArgs.asset.prompt,
        actions =
            libraryDetailActions(
                asset = libraryDetailActionsOverlayArgs.asset,
                hasImageToVideoModel = libraryDetailActionsOverlayArgs.hasImageToVideoModel,
                onEdit = {
                    libraryDetailActionsOverlayArgs.callbacks.onSendToStudio(
                        libraryDetailActionsOverlayArgs.asset.id,
                        "edit",
                        null,
                    )
                },
                onAnimate = libraryDetailActionsOverlayArgs.onAnimate,
                onQuickAnimate = {
                    libraryDetailActionsOverlayArgs.callbacks.onSendToStudio(
                        libraryDetailActionsOverlayArgs.asset.id,
                        "quick_animate",
                        null,
                    )
                },
                onSave = { libraryDetailActionsOverlayArgs.callbacks.onSaveMedia(libraryDetailActionsOverlayArgs.asset) },
                onShare = { libraryDetailActionsOverlayArgs.callbacks.onShareMedia(libraryDetailActionsOverlayArgs.asset.id) },
                onMove = { libraryDetailActionsOverlayArgs.onMove(libraryDetailActionsOverlayArgs.asset.id) },
                onDelete = { libraryDetailActionsOverlayArgs.callbacks.onDeleteMedia(libraryDetailActionsOverlayArgs.asset.id) },
            ),
        modifier = libraryDetailActionsOverlayArgs.overlayModifier,
    )
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.LibraryDetailFloatingContent(
    visible: Boolean,
    pagerState: androidx.compose.foundation.pager.PagerState,
    assets: List<StudioMediaUi>,
    onSendToStudio: (String, String, String?) -> Unit,
    onClose: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        val asset = assets[pagerState.currentPage]
        CustomAnimationPromptPane(
            onSend = { prompt ->
                onSendToStudio(asset.id, "animate", prompt)
                onClose()
            },
        )
    }
}

@Composable
private fun LibraryDetailMoveSheet(
    moveAssetId: String?,
    albums: List<LibraryAlbumUi>,
    onDismiss: () -> Unit,
    onMoveMedia: (assetId: String, targetAlbumId: String) -> Unit,
    onAddAlbum: (String) -> Unit,
) {
    moveAssetId?.let { current ->
        MoveToAlbumBottomSheet(
            albums = albums.map { it.toAlbumSelectionItem() },
            onDismiss = onDismiss,
            onMoveToAlbum = { targetAlbumId ->
                onMoveMedia(current, targetAlbumId)
                onDismiss()
            },
            onAddAlbum = onAddAlbum,
            title = "Move to Album",
        )
    }
}

// ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun libraryDetailActions(
    asset: StudioMediaUi,
    hasImageToVideoModel: Boolean,
    onEdit: () -> Unit,
    onAnimate: () -> Unit,
    onQuickAnimate: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
): List<FullscreenMediaAction> =
    buildList {
        add(fullscreenShareAction(onShare))
        add(fullscreenSaveAction(onSave))
        add(fullscreenEditAction(FullscreenMediaActionPlacement.SheetOnly, onEdit))
        add(
            FullscreenMediaAction(
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                label = "Move",
                onClick = onMove,
                placement = FullscreenMediaActionPlacement.SheetOnly,
            ),
        )
        addAll(
            fullscreenAnimateActions(
                mediaType = asset.mediaType,
                hasImageToVideoModel = hasImageToVideoModel,
                onAnimate = onAnimate,
                onQuickAnimate = onQuickAnimate,
            ),
        )
        add(fullscreenDeleteAction(onDelete))
    }
