package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.VideoPlayer
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionMark
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.shimmerEffect
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val GENERATING_SHIMMER_DURATION_MS = 1_400

@Composable
internal fun GalleryGridRow(
    rowItems: List<StudioMediaUi>,
    selectedIds: Set<String>,
    placeholderCount: Int = 0,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        rowItems.forEach { asset ->
            Box(modifier = Modifier.weight(1f)) {
                GalleryItem(
                    asset = asset,
                    isSelected = asset.id in selectedIds,
                    selectionModeActive = selectedIds.isNotEmpty(),
                    onMediaClick = onMediaClick,
                    onMediaLongClick = onMediaLongClick,
                )
            }
        }
        repeat(placeholderCount) {
            Box(modifier = Modifier.weight(1f)) {
                GeneratingPlaceholderItem()
            }
        }
        GridRemainderSpacer(itemCount = rowItems.size + placeholderCount)
    }
}

@Composable
private fun RowScope.GridRemainderSpacer(itemCount: Int) {
    if (itemCount < GRID_COLUMNS) {
        repeat(GRID_COLUMNS - itemCount) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SelectableMediaTile(
    isSelected: Boolean,
    aspectRatio: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    selectionMarkVisible: Boolean,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.(Shape) -> Unit,
) {
    // ShippopotamusSpacing.s12 is 12.dp and ShippopotamusSpacing.s8 is 8.dp, so the
    // shared scaffold uses the tokens where the two tiles previously used a token
    // (AlbumMediaItem) and the identical literal values (GalleryItem).
    val padding by animateDpAsState(
        targetValue = if (isSelected) ShippopotamusSpacing.s12 else 0.dp,
        label = "selection_padding",
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) EnclaveThemeAccessor.shapes.extraSmallCorner else 0.dp,
        label = "selection_corner_radius",
    )
    val tileShape = RoundedCornerShape(cornerRadius)

    Box(
        modifier =
            modifier
                .aspectRatio(aspectRatio)
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ).padding(padding)
                .then(
                    if (isSelected) {
                        Modifier.border(
                            width = EnclaveThemeAccessor.spec.surfacePolicy.outlinedBorderWidth,
                            color = enclaveBorderColor(),
                            shape = tileShape,
                        )
                    } else {
                        Modifier
                    },
                ),
    ) {
        content(tileShape)
        overlay()
        if (selectionMarkVisible) {
            EnclaveSelectionMark(
                selected = isSelected,
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(ShippopotamusSpacing.s8),
            )
        }
    }
}

@Composable
private fun GalleryItem(
    asset: StudioMediaUi,
    isSelected: Boolean,
    selectionModeActive: Boolean,
    onMediaClick: (String) -> Unit,
    onMediaLongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    SelectableMediaTile(
        isSelected = isSelected,
        aspectRatio = 1f,
        onClick = { onMediaClick(asset.id) },
        onLongClick = { onMediaLongClick(asset.id) },
        selectionMarkVisible = selectionModeActive && asset.albumId == null,
        modifier = modifier,
        overlay = {
            if (asset.albumId != null) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .enclaveSurface(
                                backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                                borderColor = enclaveBorderColor(),
                                withShadow = false,
                            ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = "Saved to album",
                        tint = EnclaveThemeAccessor.colors.textPrimary,
                        modifier =
                            Modifier
                                .padding(4.dp)
                                .size(16.dp),
                    )
                }
            }
        },
    ) { tileShape ->
        if (asset.mediaType == AlbumMediaTypeUi.VIDEO) {
            VideoPlayer(
                localUri = asset.localUri,
                contentDescription = asset.prompt,
                autoPlay = true,
                controlsEnabled = false,
                muted = true,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape),
            )
        } else if (asset.mediaType == AlbumMediaTypeUi.MUSIC) {
            MusicPlaceholder(
                iconSize = 48.dp,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape),
                background =
                    Brush.verticalGradient(
                        colors =
                            listOf(
                                EnclaveThemeAccessor.colors.surfaceSunken,
                                EnclaveThemeAccessor.colors.surfaceSunken,
                            ),
                    ),
                tint = EnclaveThemeAccessor.colors.accent,
            )
        } else {
            AsyncImage(
                model = asset.localUri,
                contentDescription = null,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun GeneratingPlaceholderItem(modifier: Modifier = Modifier) {
    val baseColor = EnclaveThemeAccessor.colors.surfaceSunken
    val highlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.14f)

    val transition = rememberInfiniteTransition(label = "studio_generating_shimmer")
    val shimmerProgress =
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = GENERATING_SHIMMER_DURATION_MS, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "studio_generating_shimmer_progress",
        )

    Box(
        modifier =
            modifier
                .aspectRatio(1f)
                .fillMaxWidth()
                .shimmerEffect(
                    progressState = shimmerProgress,
                    baseColor = baseColor,
                    highlightColor = highlightColor,
                ),
    )
}

@Preview(showBackground = true)
@Composable
private fun GeneratingPlaceholderItemPreview() {
    EnclaveTheme(darkTheme = true) {
        Box(
            modifier =
                Modifier
                    .padding(20.dp)
                    .width(160.dp),
        ) {
            GeneratingPlaceholderItem()
        }
    }
}
