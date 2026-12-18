package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.shimmerEffect
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val SKELETON_TITLE_WIDTH_FRACTION = 0.72f
private const val SKELETON_SUBTITLE_WIDTH_FRACTION = 0.44f

@Composable
internal fun AlbumSkeletonGrid(
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "gallery_shimmer")
    val progress =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation =
                        tween(
                            durationMillis = 1500,
                            easing = LinearEasing,
                        ),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "gallery_shimmer_progress",
        )
    val baseColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.06f)
    val highlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.16f)

    LazyVerticalGrid(
        columns = GridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = EnclaveThemeAccessor.screenHorizontalPadding,
                top = ShippopotamusSpacing.s4 + topPadding,
                end = EnclaveThemeAccessor.screenHorizontalPadding,
                bottom = EnclaveThemeAccessor.screenHorizontalPadding,
            ),
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        items(count = 6, key = { index -> "album-skeleton-$index" }) {
            AlbumSkeletonItem(
                progress = progress,
                baseColor = baseColor,
                highlightColor = highlightColor,
            )
        }
    }
}

@Composable
private fun AlbumSkeletonItem(
    progress: State<Float>,
    baseColor: Color,
    highlightColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .shimmerEffect(
                        progressState = progress,
                        baseColor = baseColor,
                        highlightColor = highlightColor,
                    ),
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Box(
            modifier =
                Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxWidth(SKELETON_TITLE_WIDTH_FRACTION)
                    .height(16.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .shimmerEffect(
                        progressState = progress,
                        baseColor = baseColor,
                        highlightColor = highlightColor,
                    ),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier =
                Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxWidth(SKELETON_SUBTITLE_WIDTH_FRACTION)
                    .height(12.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .shimmerEffect(
                        progressState = progress,
                        baseColor = baseColor,
                        highlightColor = highlightColor,
                    ),
        )
    }
}

@Composable
internal fun EmptyAlbumContent(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.padding(ShippopotamusSpacing.s32),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "No items yet",
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}
