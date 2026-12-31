package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Composable
internal fun StudioErrorEffect(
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
internal fun StudioGenerationScrollEffect(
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

@Composable
internal fun StudioThresholdScrollEffect(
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
