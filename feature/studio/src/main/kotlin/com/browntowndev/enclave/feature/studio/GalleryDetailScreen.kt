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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.browntowndev.enclave.core.ui.component.FullscreenMediaAction
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsOverlay
import com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold
import com.browntowndev.enclave.core.ui.component.FullscreenMediaPagerContent
import com.browntowndev.enclave.core.ui.component.FullscreenMediaViewer
import com.browntowndev.enclave.core.ui.component.sheet.CustomAnimationPromptPane
import com.browntowndev.enclave.core.ui.component.sheet.MoveToAlbumBottomSheet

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
    onShowSnackbar: (String, String?) -> Unit,
    hasImageToVideoModel: Boolean = false,
    saveViewModel: FullscreenMediaSaveViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(saveViewModel) {
        saveViewModel.saveFeedback.collect { message ->
            onShowSnackbar(message, null)
        }
    }
    val album =
        remember(albums, albumId) {
            albums.find { it.id == albumId }
        }
    val assets = album?.items ?: emptyList()
    val initialIndex =
        remember(assets, assetId) {
            assets.indexOfFirst { it.id == assetId }.coerceAtLeast(0)
        }
    var showCustomPromptInput by remember { mutableStateOf(false) }
    var pendingMoveAssetId by remember { mutableStateOf<String?>(null) }

    FullscreenMediaDetailScaffold(
        modifier = modifier,
        onClose = onNavigateBack,
        hasContent = assets.isNotEmpty(),
    ) { padding ->
        val pagerState =
            rememberPagerState(
                initialPage = initialIndex,
                pageCount = { assets.size },
            )

        BackHandler(enabled = showCustomPromptInput) {
            showCustomPromptInput = false
        }

        FullscreenMediaPagerContent(
            pagerState = pagerState,
            modifier = Modifier.padding(padding),
            pageContent = { page ->
                val asset = assets[page]
                FullscreenMediaViewer(
                    localUri = asset.bestUri?.toString() ?: "",
                    mediaType = asset.mediaType,
                    contentDescription = asset.prompt,
                    modifier = Modifier.fillMaxSize(),
                )
            },
            pageActionsOverlay = { page, overlayModifier ->
                val asset = assets[page]
                FullscreenMediaActionsOverlay(
                    prompt = asset.prompt,
                    actions =
                        galleryDetailActions(
                            asset = asset,
                            hasImageToVideoModel = hasImageToVideoModel,
                            onEdit = { onSendToStudio(asset.id, "edit", null) },
                            onAnimate = { showCustomPromptInput = true },
                            onQuickAnimate = { onSendToStudio(asset.id, "quick_animate", null) },
                            onSave = { saveViewModel.saveToGallery(asset) },
                            onShare = { onShareMedia(asset.id) },
                            onMove = { pendingMoveAssetId = asset.id },
                            onDelete = { onDeleteMedia(asset.id) },
                        ),
                    modifier = overlayModifier,
                )
            },
            floatingBottomContent = {
                AnimatedVisibility(
                    visible = showCustomPromptInput,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    val asset = assets[pagerState.currentPage]
                    CustomAnimationPromptPane(
                        onSend = { prompt ->
                            onSendToStudio(asset.id, "animate", prompt)
                            showCustomPromptInput = false
                        },
                    )
                }
            },
        )

        pendingMoveAssetId?.let { moveAssetId ->
            MoveToAlbumBottomSheet(
                albums = albums.map { it.toAlbumSelectionItem() },
                onDismiss = { pendingMoveAssetId = null },
                onMoveToAlbum = { targetAlbumId ->
                    onMoveMedia(moveAssetId, targetAlbumId)
                    pendingMoveAssetId = null
                },
                onAddAlbum = onAddAlbum,
                title = "Move to Album",
            )
        }
    }
}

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
