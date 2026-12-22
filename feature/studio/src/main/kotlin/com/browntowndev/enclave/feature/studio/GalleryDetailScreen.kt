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

// ENC-943 (LongParameterList, 12 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun GalleryDetailScreen(
    albumId: String,
    assetId: String,
    albums: List<GalleryAlbumUi>,
    onNavigateBack: () -> Unit,
    onShareMedia: (String) -> Unit,
    onSendToStudio: (String, String, String?) -> Unit,
    onDeleteMedia: (String) -> Unit,
    onMoveMedia: (assetId: String, targetAlbumId: String) -> Unit,
    onAddAlbum: (String) -> Unit,
    onSaveMedia: (StudioMediaUi) -> Unit,
    hasImageToVideoModel: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val album = rememberGalleryAlbum(albums = albums, albumId = albumId)
    val assets = album?.items ?: emptyList()
    val initialIndex = rememberGalleryInitialIndex(assets = assets, assetId = assetId)
    var showCustomPromptInput by remember { mutableStateOf(false) }
    var pendingMoveAssetId by remember { mutableStateOf<String?>(null) }
    val detailCallbacks =
        GalleryDetailCallbacks(
            onSendToStudio = onSendToStudio,
            onSaveMedia = onSaveMedia,
            onShareMedia = onShareMedia,
            onDeleteMedia = onDeleteMedia,
        )

    FullscreenMediaDetailScaffold(
        modifier = modifier,
        onClose = onNavigateBack,
        hasContent = assets.isNotEmpty(),
    ) { padding ->
        val pagerState = rememberGalleryDetailPagerState(initialIndex = initialIndex, assets = assets)

        BackHandler(enabled = showCustomPromptInput) {
            showCustomPromptInput = false
        }

        FullscreenMediaPagerContent(
            pagerState = pagerState,
            modifier = Modifier.padding(padding),
            pageContent = { page ->
                GalleryDetailPageContent(asset = assets[page])
            },
            pageActionsOverlay = { page, overlayModifier ->
                GalleryDetailActionsOverlay(
                    galleryDetailActionsOverlayArgs = GalleryDetailActionsOverlayArgs(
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
                GalleryDetailFloatingContent(
                    visible = showCustomPromptInput,
                    pagerState = pagerState,
                    assets = assets,
                    onSendToStudio = onSendToStudio,
                    onClose = { showCustomPromptInput = false },
                )
            },
        )

        GalleryDetailMoveSheet(
            moveAssetId = pendingMoveAssetId,
            albums = albums,
            onDismiss = { pendingMoveAssetId = null },
            onMoveMedia = onMoveMedia,
            onAddAlbum = onAddAlbum,
        )
    }
}

private class GalleryDetailCallbacks(
    val onSendToStudio: (String, String, String?) -> Unit,
    val onSaveMedia: (StudioMediaUi) -> Unit,
    val onShareMedia: (String) -> Unit,
    val onDeleteMedia: (String) -> Unit,
)

@Composable
private fun rememberGalleryAlbum(
    albums: List<GalleryAlbumUi>,
    albumId: String,
): GalleryAlbumUi? =
    remember(albums, albumId) {
        albums.find { it.id == albumId }
    }

@Composable
private fun rememberGalleryInitialIndex(
    assets: List<StudioMediaUi>,
    assetId: String,
): Int =
    remember(assets, assetId) {
        assets.indexOfFirst { it.id == assetId }.coerceAtLeast(0)
    }

@Composable
private fun rememberGalleryDetailPagerState(
    initialIndex: Int,
    assets: List<StudioMediaUi>,
): androidx.compose.foundation.pager.PagerState =
    rememberPagerState(
        initialPage = initialIndex,
        pageCount = { assets.size },
    )

@Composable
private fun GalleryDetailPageContent(asset: StudioMediaUi) {
    FullscreenMediaViewer(
        localUri = asset.bestUri?.toString() ?: "",
        mediaType = asset.mediaType,
        contentDescription = asset.prompt,
        modifier = Modifier.fillMaxSize(),
    )
}

private data class GalleryDetailActionsOverlayArgs(
    val asset: StudioMediaUi,
    val overlayModifier: Modifier,
    val hasImageToVideoModel: Boolean,
    val callbacks: GalleryDetailCallbacks,
    val onAnimate: () -> Unit,
    val onMove: (String) -> Unit,
)

@Composable
private fun GalleryDetailActionsOverlay(
    galleryDetailActionsOverlayArgs: GalleryDetailActionsOverlayArgs,
) {
    FullscreenMediaActionsOverlay(
        prompt = galleryDetailActionsOverlayArgs.asset.prompt,
        actions =
            galleryDetailActions(
                asset = galleryDetailActionsOverlayArgs.asset,
                hasImageToVideoModel = galleryDetailActionsOverlayArgs.hasImageToVideoModel,
                onEdit =
                    { galleryDetailActionsOverlayArgs.callbacks.onSendToStudio(galleryDetailActionsOverlayArgs.asset.id, "edit", null) },
                onAnimate = galleryDetailActionsOverlayArgs.onAnimate,
                onQuickAnimate =
                    { galleryDetailActionsOverlayArgs
                        .callbacks
                        
                        
                        
                        .onSendToStudio(galleryDetailActionsOverlayArgs
                        
                        .asset
                        .id, "quick_animate", null) },
                onSave = { galleryDetailActionsOverlayArgs.callbacks.onSaveMedia(galleryDetailActionsOverlayArgs.asset) },
                onShare = { galleryDetailActionsOverlayArgs.callbacks.onShareMedia(galleryDetailActionsOverlayArgs.asset.id) },
                onMove = { galleryDetailActionsOverlayArgs.onMove(galleryDetailActionsOverlayArgs.asset.id) },
                onDelete = { galleryDetailActionsOverlayArgs.callbacks.onDeleteMedia(galleryDetailActionsOverlayArgs.asset.id) },
            ),
        modifier = galleryDetailActionsOverlayArgs.overlayModifier,
    )
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.GalleryDetailFloatingContent(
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
private fun GalleryDetailMoveSheet(
    moveAssetId: String?,
    albums: List<GalleryAlbumUi>,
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
internal fun galleryDetailActions(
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
