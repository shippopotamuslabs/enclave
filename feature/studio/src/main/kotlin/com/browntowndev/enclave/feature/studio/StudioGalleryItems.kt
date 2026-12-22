package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.core.animateDpAsState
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
import com.browntowndev.enclave.core.ui.component.rememberEnclaveShimmer
import com.browntowndev.enclave.core.ui.component.shimmerEffect
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

private const val GENERATING_SHIMMER_DURATION_MS = 1_400

internal data class GalleryGridRowArgs(
    val rowItems: List<StudioMediaUi>,
    val selectedIds: Set<String>,
    val placeholderCount: Int = 0,
    val onMediaClick: (String) -> Unit,
    val onMediaLongClick: (String) -> Unit,
)

@Composable
internal fun GalleryGridRow(
    galleryGridRowArgs: GalleryGridRowArgs,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        galleryGridRowArgs.rowItems.forEach { asset ->
            Box(modifier = Modifier.weight(1f)) {
                GalleryItem(
                    galleryItemArgs = GalleryItemArgs(
                        asset = asset,
                        isSelected = asset.id in galleryGridRowArgs.selectedIds,
                        selectionModeActive = galleryGridRowArgs.selectedIds.isNotEmpty(),
                        onMediaClick = galleryGridRowArgs.onMediaClick,
                        onMediaLongClick = galleryGridRowArgs.onMediaLongClick,
                    ),
                )
            }
        }
        repeat(galleryGridRowArgs.placeholderCount) {
            Box(modifier = Modifier.weight(1f)) {
                GeneratingPlaceholderItem()
            }
        }
        GridRemainderSpacer(itemCount = galleryGridRowArgs.rowItems.size + galleryGridRowArgs.placeholderCount)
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

internal data class SelectableMediaTileArgs(
    val isSelected: Boolean,
    val aspectRatio: Float,
    val onClick: () -> Unit,
    val onLongClick: () -> Unit,
    val selectionMarkVisible: Boolean,
    val overlay: @Composable BoxScope.() -> Unit = {},
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SelectableMediaTile(
    selectableMediaTileArgs: SelectableMediaTileArgs,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(Shape) -> Unit,
) {
    // ShippopotamusSpacing.s12 is 12.dp and ShippopotamusSpacing.s8 is 8.dp, so the
    // shared scaffold uses the tokens where the two tiles previously used a token
    // (AlbumMediaItem) and the identical literal values (GalleryItem).
    val overlay = selectableMediaTileArgs.overlay
    val padding by animateDpAsState(
        targetValue = if (selectableMediaTileArgs.isSelected) ShippopotamusSpacing.s12 else 0.dp,
        label = "selection_padding",
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (selectableMediaTileArgs.isSelected) EnclaveThemeAccessor.shapes.extraSmallCorner else 0.dp,
        label = "selection_corner_radius",
    )
    val tileShape = RoundedCornerShape(cornerRadius)

    Box(
        modifier =
            modifier
                .aspectRatio(selectableMediaTileArgs.aspectRatio)
                .fillMaxWidth()
                .combinedClickable(
                    onClick = selectableMediaTileArgs.onClick,
                    onLongClick = selectableMediaTileArgs.onLongClick,
                ).padding(padding)
                .then(
                    if (selectableMediaTileArgs.isSelected) {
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
        if (selectableMediaTileArgs.selectionMarkVisible) {
            EnclaveSelectionMark(
                selected = selectableMediaTileArgs.isSelected,
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(ShippopotamusSpacing.s8),
            )
        }
    }
}

private data class GalleryItemArgs(
    val asset: StudioMediaUi,
    val isSelected: Boolean,
    val selectionModeActive: Boolean,
    val onMediaClick: (String) -> Unit,
    val onMediaLongClick: (String) -> Unit,
)

@Composable
private fun GalleryItem(
    galleryItemArgs: GalleryItemArgs,
    modifier: Modifier = Modifier,
) {
    SelectableMediaTile(
        selectableMediaTileArgs = SelectableMediaTileArgs(
            isSelected = galleryItemArgs.isSelected,
            aspectRatio = 1f,
            onClick = { galleryItemArgs.onMediaClick(galleryItemArgs.asset.id) },
            onLongClick = { galleryItemArgs.onMediaLongClick(galleryItemArgs.asset.id) },
            selectionMarkVisible = galleryItemArgs.selectionModeActive && galleryItemArgs.asset.albumId == null,
            overlay = {
            if (galleryItemArgs.asset.albumId != null) {
                GallerySavedBadge()
            }
        },
        ),
        modifier = modifier,
    ) { tileShape ->
        GalleryTileContent(asset = galleryItemArgs.asset, tileShape = tileShape)
    }
}

@Composable
private fun BoxScope.GallerySavedBadge() {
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
                    .padding(ShippopotamusSpacing.s4)
                    .size(16.dp),
        )
    }
}

@Composable
private fun GalleryTileContent(
    asset: StudioMediaUi,
    tileShape: Shape,
) {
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

@Composable
private fun GeneratingPlaceholderItem(modifier: Modifier = Modifier) {
    val shimmer =
        rememberEnclaveShimmer(
            baseColor = EnclaveThemeAccessor.colors.surfaceSunken,
            highlightColor = EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.14f),
            durationMillis = GENERATING_SHIMMER_DURATION_MS,
            label = "studio_generating_shimmer",
        )

    Box(
        modifier =
            modifier
                .aspectRatio(1f)
                .fillMaxWidth()
                .shimmerEffect(shimmer),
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
