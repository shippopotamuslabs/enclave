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

// ENC-1439 keep (LongParameterList): public studio-detail screen bound by the navigation graph and preview scenes; its 10 params are the asset plus distinct media/navigation callbacks the destination contract threads in.
@Suppress("LongParameterList")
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

internal data class DetailContentArgs(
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
internal fun DetailContent(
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
                callbacks =
                    StudioDetailActionCallbacks(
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

/** Callbacks for [studioDetailActions] (ENC-1439 grouping). */
internal data class StudioDetailActionCallbacks(
    val onEdit: () -> Unit,
    val onAnimate: (Boolean) -> Unit,
    val onSave: () -> Unit,
    val onShare: () -> Unit,
    val onDelete: () -> Unit,
)

internal fun studioDetailActions(
    asset: StudioMediaUi,
    hasImageToVideoModel: Boolean,
    callbacks: StudioDetailActionCallbacks,
): List<FullscreenMediaAction> =
    buildList {
        add(fullscreenShareAction(callbacks.onShare))
        add(fullscreenSaveAction(callbacks.onSave))
        add(fullscreenEditAction(FullscreenMediaActionPlacement.PrimaryBar, callbacks.onEdit))
        addAll(
            fullscreenAnimateActions(
                mediaType = asset.mediaType,
                hasImageToVideoModel = hasImageToVideoModel,
                onAnimate = { callbacks.onAnimate(false) },
                onQuickAnimate = { callbacks.onAnimate(true) },
            ),
        )
        add(fullscreenDeleteAction(callbacks.onDelete))
    }
