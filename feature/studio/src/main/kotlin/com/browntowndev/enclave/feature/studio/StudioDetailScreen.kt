package com.browntowndev.enclave.feature.studio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.FullscreenMediaAction
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionPlacement
import com.browntowndev.enclave.core.ui.component.FullscreenMediaActionsOverlay
import com.browntowndev.enclave.core.ui.component.FullscreenMediaDetailScaffold
import com.browntowndev.enclave.core.ui.component.FullscreenMediaPagerContent
import com.browntowndev.enclave.core.ui.component.FullscreenMediaViewer
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.component.sheet.CustomAnimationPromptPane
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioDetailScreen(
    assetId: String,
    assets: List<StudioMediaUi>,
    onNavigateBack: () -> Unit,
    onEditMedia: (String) -> Unit,
    onAnimateMedia: (String, Boolean, String?) -> Unit,
    onShareMedia: (String) -> Unit,
    onDeleteMedia: (String) -> Unit,
    onSaveMedia: (StudioMediaUi) -> Unit,
    videoGenerationState: VideoGenerationState = VideoGenerationState.Idle,
    hasImageToVideoModel: Boolean = false,
) {
    val initialIndex =
        remember(assets, assetId) {
            assets.indexOfFirst { it.id == assetId }.coerceAtLeast(0)
        }
    FullscreenMediaDetailScaffold(
        onClose = onNavigateBack,
        hasContent = assets.isNotEmpty(),
    ) { padding ->
        DetailContent(
            detailContentArgs = DetailContentArgs(
                assets = assets,
                initialIndex = initialIndex,
                videoGenerationState = videoGenerationState,
                hasImageToVideoModel = hasImageToVideoModel,
                onEdit = { asset ->
                onEditMedia(asset.id)
                onNavigateBack()
            },
                onAnimate = { asset, autoAnimate, customPrompt ->
                onAnimateMedia(asset.id, autoAnimate, customPrompt)
            },
                onSave = onSaveMedia,
                onShare = { asset ->
                onShareMedia(asset.id)
            },
                onDelete = { asset ->
                onDeleteMedia(asset.id)
                onNavigateBack()
            },
            ),
            modifier = Modifier.padding(padding),
        )
    }
}

private data class DetailContentArgs(
    val assets: List<StudioMediaUi>,
    val initialIndex: Int,
    val videoGenerationState: VideoGenerationState,
    val hasImageToVideoModel: Boolean,
    val onEdit: (StudioMediaUi) -> Unit,
    val onAnimate: (StudioMediaUi, Boolean, String?) -> Unit,
    val onSave: (StudioMediaUi) -> Unit,
    val onShare: (StudioMediaUi) -> Unit,
    val onDelete: (StudioMediaUi) -> Unit,
)

@Composable
private fun DetailContent(
    detailContentArgs: DetailContentArgs,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberDetailPagerState(initialIndex = detailContentArgs.initialIndex, assets = detailContentArgs.assets)
    var showCustomPromptInput by remember { mutableStateOf(false) }
    val detailCallbacks =
        DetailCallbacks(
            onEdit = detailContentArgs.onEdit,
            onAnimate = detailContentArgs.onAnimate,
            onSave = detailContentArgs.onSave,
            onShare = detailContentArgs.onShare,
            onDelete = detailContentArgs.onDelete,
        )

    DetailInitialPageEffect(pagerState = pagerState, initialIndex = detailContentArgs.initialIndex, assets = detailContentArgs.assets)

    BackHandler(enabled = showCustomPromptInput) {
        showCustomPromptInput = false
    }

    FullscreenMediaPagerContent(
        pagerState = pagerState,
        modifier = modifier.fillMaxSize(),
        pageContent = { page ->
            DetailMedia(
                asset = detailContentArgs.assets[page],
                videoGenerationState = detailContentArgs.videoGenerationState,
            )
        },
        pageActionsOverlay = { page, overlayModifier ->
            DetailActionsOverlay(
                asset = detailContentArgs.assets[page],
                overlayModifier = overlayModifier,
                hasImageToVideoModel = detailContentArgs.hasImageToVideoModel,
                callbacks = detailCallbacks,
                onShowCustomPrompt = { showCustomPromptInput = true },
            )
        },
        floatingBottomContent = {
            DetailFloatingContent(
                visible = showCustomPromptInput,
                pagerState = pagerState,
                assets = detailContentArgs.assets,
                onAnimate = detailContentArgs.onAnimate,
                onClose = { showCustomPromptInput = false },
            )
        },
    )
}

private class DetailCallbacks(
    val onEdit: (StudioMediaUi) -> Unit,
    val onAnimate: (StudioMediaUi, Boolean, String?) -> Unit,
    val onSave: (StudioMediaUi) -> Unit,
    val onShare: (StudioMediaUi) -> Unit,
    val onDelete: (StudioMediaUi) -> Unit,
)

@Composable
private fun rememberDetailPagerState(
    initialIndex: Int,
    assets: List<StudioMediaUi>,
): androidx.compose.foundation.pager.PagerState =
    rememberPagerState(
        initialPage = initialIndex,
        pageCount = { assets.size },
    )

@Composable
private fun DetailInitialPageEffect(
    pagerState: androidx.compose.foundation.pager.PagerState,
    initialIndex: Int,
    assets: List<StudioMediaUi>,
) {
    LaunchedEffect(initialIndex) {
        if (initialIndex >= 0 && initialIndex < assets.size) {
            pagerState.scrollToPage(initialIndex)
        }
    }
}

@Composable
private fun DetailActionsOverlay(
    asset: StudioMediaUi,
    overlayModifier: Modifier,
    hasImageToVideoModel: Boolean,
    callbacks: DetailCallbacks,
    onShowCustomPrompt: () -> Unit,
) {
    FullscreenMediaActionsOverlay(
        prompt = asset.prompt,
        actions =
            studioDetailActions(
                asset = asset,
                hasImageToVideoModel = hasImageToVideoModel,
                onEdit = { callbacks.onEdit(asset) },
                onAnimate = { autoAnimate ->
                    if (autoAnimate) {
                        callbacks.onAnimate(asset, true, null)
                    } else {
                        onShowCustomPrompt()
                    }
                },
                onSave = { callbacks.onSave(asset) },
                onShare = { callbacks.onShare(asset) },
                onDelete = { callbacks.onDelete(asset) },
            ),
        modifier = overlayModifier,
    )
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.DetailFloatingContent(
    visible: Boolean,
    pagerState: androidx.compose.foundation.pager.PagerState,
    assets: List<StudioMediaUi>,
    onAnimate: (StudioMediaUi, Boolean, String?) -> Unit,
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
                onAnimate(asset, true, prompt)
                onClose()
            },
        )
    }
}

@Composable
private fun DetailMedia(
    asset: StudioMediaUi,
    videoGenerationState: VideoGenerationState,
    modifier: Modifier = Modifier,
) {
    val generatedVideoUri =
        (videoGenerationState as? VideoGenerationState.Success)
            ?.takeIf { it.sourceAssetId == asset.id }
            ?.localUri
    val isLoading =
        videoGenerationState is VideoGenerationState.Loading &&
            videoGenerationState.sourceAssetId == asset.id

    Box(modifier = modifier.fillMaxSize()) {
        FullscreenMediaViewer(
            localUri = generatedVideoUri ?: asset.effectiveLocalUri(),
            mediaType =
                if (generatedVideoUri != null) {
                    AlbumMediaTypeUi.VIDEO
                } else {
                    asset.mediaType
                },
            contentDescription = asset.prompt,
            modifier = Modifier.fillMaxSize(),
        )

        if (isLoading) {
            val colors = EnclaveThemeAccessor.colors
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(colors.mediaStage.copy(alpha = 0.42f))
                        .semantics { contentDescription = "Animating image" },
                contentAlignment = Alignment.Center,
            ) {
                EnclaveCircularProgressIndicator(
                    color = colors.onMedia,
                    trackColor = colors.onMedia.copy(alpha = 0.3f),
                )
            }
        }
    }
}

internal fun studioDetailActions(
    asset: StudioMediaUi,
    hasImageToVideoModel: Boolean,
    onEdit: () -> Unit,
    onAnimate: (Boolean) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
): List<FullscreenMediaAction> =
    buildList {
        add(fullscreenShareAction(onShare))
        add(fullscreenSaveAction(onSave))
        add(fullscreenEditAction(FullscreenMediaActionPlacement.PrimaryBar, onEdit))
        addAll(
            fullscreenAnimateActions(
                mediaType = asset.mediaType,
                hasImageToVideoModel = hasImageToVideoModel,
                onAnimate = { onAnimate(false) },
                onQuickAnimate = { onAnimate(true) },
            ),
        )
        add(fullscreenDeleteAction(onDelete))
    }

@Preview(name = "Image detail", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun StudioDetailImagePreview() {
    DetailContent(
        detailContentArgs = DetailContentArgs(
            assets = listOf(previewAsset()),
            initialIndex = 0,
            videoGenerationState = VideoGenerationState.Idle,
            hasImageToVideoModel = true,
            onEdit = {},
            onAnimate = { _, _, _ -> },
            onSave = {},
            onShare = {},
            onDelete = {},
        ),
    )
}

@Preview(name = "Loading animation", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun StudioDetailLoadingPreview() {
    DetailContent(
        detailContentArgs = DetailContentArgs(
            assets = listOf(previewAsset()),
            initialIndex = 0,
            videoGenerationState = VideoGenerationState.Loading("asset-1"),
            hasImageToVideoModel = true,
            onEdit = {},
            onAnimate = { _, _, _ -> },
            onSave = {},
            onShare = {},
            onDelete = {},
        ),
    )
}

@Preview(name = "Generated video", showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun StudioDetailVideoPreview() {
    DetailContent(
        detailContentArgs = DetailContentArgs(
            assets = listOf(previewAsset()),
            initialIndex = 0,
            videoGenerationState = VideoGenerationState.Success("asset-1", "file:///preview.mp4"),
            hasImageToVideoModel = true,
            onEdit = {},
            onAnimate = { _, _, _ -> },
            onSave = {},
            onShare = {},
            onDelete = {},
        ),
    )
}

private fun previewAsset(): StudioMediaUi =
    StudioMediaUi(
        id = "asset-1",
        localUri = "file:///preview.png",
        prompt = "Cinematic mountain lake at sunrise",
        mediaType = AlbumMediaTypeUi.IMAGE,
        createdAt = 1L,
    )
