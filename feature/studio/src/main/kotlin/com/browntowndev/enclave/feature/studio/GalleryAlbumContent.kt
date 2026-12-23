package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.browntowndev.enclave.core.ui.component.VideoThumbnail
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionMark
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

internal const val ALBUM_GRID_COLUMNS = 2
private const val ALBUM_COVER_GRID_COLUMNS = 2

internal data class AlbumGridArgs(
    val albums: List<GalleryAlbumUi>,
    val selectedAlbumIds: Set<String>,
    val videoThumbnails: Map<String, Bitmap?>,
    val onAlbumClick: (String) -> Unit,
    val onAlbumSelectionToggled: (String) -> Unit,
    val topPadding: Dp,
)

@Composable
internal fun AlbumGrid(
    albumGridArgs: AlbumGridArgs,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding =
            PaddingValues(
                start = EnclaveThemeAccessor.screenHorizontalPadding,
                top = ShippopotamusSpacing.s4 + albumGridArgs.topPadding,
                end = EnclaveThemeAccessor.screenHorizontalPadding,
                bottom = EnclaveThemeAccessor.screenHorizontalPadding,
            ),
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        items(
            items = albumGridArgs.albums,
            key = { album -> album.id },
            contentType = { "album_card" },
        ) { album ->
            AlbumCard(
                albumCardArgs = AlbumCardArgs(
                    album = album,
                    isSelected = album.id in albumGridArgs.selectedAlbumIds,
                    selectionModeActive = albumGridArgs.selectedAlbumIds.isNotEmpty(),
                    videoThumbnails = albumGridArgs.videoThumbnails,
                    onClick = { albumGridArgs.onAlbumClick(album.id) },
                    onSelectionToggled = { albumGridArgs.onAlbumSelectionToggled(album.id) },
                ),
            )
        }
    }
}

private data class AlbumCardArgs(
    val album: GalleryAlbumUi,
    val isSelected: Boolean,
    val selectionModeActive: Boolean,
    val videoThumbnails: Map<String, Bitmap?>,
    val onClick: () -> Unit,
    val onSelectionToggled: () -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(
    albumCardArgs: AlbumCardArgs,
    modifier: Modifier = Modifier,
) {
    val padding by animateDpAsState(
        targetValue = if (albumCardArgs.isSelected) ShippopotamusSpacing.s12 else 0.dp,
        label = "selection_padding",
    )
    val cornerRadius by animateDpAsState(
        targetValue = EnclaveThemeAccessor.shapes.extraSmallCorner,
        label = "selection_corner_radius",
    )
    val coverShape = RoundedCornerShape(cornerRadius)

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(padding)
                .combinedClickable(
                    onClick = albumCardArgs.onClick,
                    onLongClick = albumCardArgs.onSelectionToggled,
                ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(coverShape),
        ) {
            AlbumCover(
                items = albumCardArgs.album.coverItems,
                videoThumbnails = albumCardArgs.videoThumbnails,
                modifier = Modifier.fillMaxWidth(),
            )
            if (albumCardArgs.selectionModeActive) {
                EnclaveSelectionMark(
                    selected = albumCardArgs.isSelected,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(ShippopotamusSpacing.s8),
                )
            }
        }
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        Column(modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s8)) {
            Text(
                text = albumCardArgs.album.name,
                style = EnclaveThemeAccessor.spec.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${albumCardArgs.album.itemCount} ${if (albumCardArgs.album.itemCount == 1) "item" else "items"}",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AlbumCover(
    items: List<StudioMediaUi>,
    videoThumbnails: Map<String, Bitmap?>,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .aspectRatio(1f)
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ),
    ) {
        if (items.isEmpty()) {
            EmptyAlbumCover()
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(ALBUM_COVER_GRID_COLUMNS),
                userScrollEnabled = false,
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(
                    items = items,
                    key = { item -> item.id },
                    contentType = { item -> item.mediaType },
                ) { item ->
                    AlbumCoverItem(
                        item = item,
                        videoThumbnail = videoThumbnails[item.id],
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyAlbumCover(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Image,
            contentDescription = null,
            modifier = Modifier.size(36.dp),
            tint = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
internal fun MusicPlaceholder(
    iconSize: Dp,
    modifier: Modifier = Modifier,
    background: Brush =
        Brush.verticalGradient(
            colors =
                listOf(
                    EnclaveThemeAccessor.colors.accent.copy(alpha = 0.3f),
                    EnclaveThemeAccessor.colors.mediaStage,
                ),
        ),
    tint: Color = EnclaveThemeAccessor.colors.onMedia,
) {
    Box(
        modifier = modifier.background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.MusicNote,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun AlbumCoverItem(
    item: StudioMediaUi,
    videoThumbnail: Bitmap?,
    modifier: Modifier = Modifier,
) {
    val itemModifier = modifier.aspectRatio(1f)

    if (item.mediaType == AlbumMediaTypeUi.VIDEO) {
        VideoThumbnail(
            videoUri = item.bestUri?.toString() ?: "",
            thumbnail = videoThumbnail,
            contentDescription = item.prompt,
            modifier = itemModifier,
        )
    } else if (item.mediaType == AlbumMediaTypeUi.MUSIC) {
        MusicPlaceholder(
            iconSize = 24.dp,
            modifier = itemModifier,
        )
    } else {
        AsyncImage(
            model = item.bestUri,
            contentDescription = null,
            modifier = itemModifier,
            contentScale = ContentScale.Crop,
        )
    }
}

internal data class AlbumItemGridArgs(
    val album: GalleryAlbumUi,
    val selectedMediaItemIds: Set<String>,
    val videoThumbnails: Map<String, Bitmap?>,
    val onMediaItemMeasured: (String, Float) -> Unit,
    val onMediaItemClick: (String) -> Unit,
    val onMediaItemSelectionToggled: (String) -> Unit,
    val topPadding: Dp,
)

@Composable
internal fun AlbumItemGrid(
    albumItemGridArgs: AlbumItemGridArgs,
    modifier: Modifier = Modifier,
) {
    if (albumItemGridArgs.album.items.isEmpty()) {
        EmptyAlbumContent(modifier = modifier.fillMaxSize())
        return
    }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = albumItemGridArgs.topPadding),
    ) {
        items(
            items = albumItemGridArgs.album.items,
            key = { item -> item.id },
            contentType = { "media_item" },
        ) { item ->
            AlbumMediaItem(
                albumMediaItemArgs = AlbumMediaItemArgs(
                    item = item,
                    isSelected = item.id in albumItemGridArgs.selectedMediaItemIds,
                    selectionModeActive = albumItemGridArgs.selectedMediaItemIds.isNotEmpty(),
                    videoThumbnail = albumItemGridArgs.videoThumbnails[item.id],
                    onMediaItemMeasured = albumItemGridArgs.onMediaItemMeasured,
                    onClick = { albumItemGridArgs.onMediaItemClick(item.id) },
                    onSelectionToggled = { albumItemGridArgs.onMediaItemSelectionToggled(item.id) },
                ),
            )
        }
    }
}

private data class AlbumMediaItemArgs(
    val item: StudioMediaUi,
    val isSelected: Boolean,
    val selectionModeActive: Boolean,
    val videoThumbnail: Bitmap?,
    val onMediaItemMeasured: (String, Float) -> Unit,
    val onClick: () -> Unit,
    val onSelectionToggled: () -> Unit,
)

@Composable
private fun AlbumMediaItem(
    albumMediaItemArgs: AlbumMediaItemArgs,
    modifier: Modifier = Modifier,
) {
    SelectableMediaTile(
        selectableMediaTileArgs = SelectableMediaTileArgs(
            isSelected = albumMediaItemArgs.isSelected,
            aspectRatio = albumMediaItemArgs.item.aspectRatio ?: 1.0f,
            onClick = {
            if (albumMediaItemArgs.selectionModeActive) {
                albumMediaItemArgs.onSelectionToggled()
            } else {
                albumMediaItemArgs.onClick()
            }
        },
            onLongClick = { albumMediaItemArgs.onSelectionToggled() },
            selectionMarkVisible = albumMediaItemArgs.selectionModeActive,
            overlay = {
            AlbumMediaTypeBadge(mediaType = albumMediaItemArgs.item.mediaType)
        },
        ),
        modifier = modifier,
    ) { tileShape ->
        AlbumMediaTileContent(
            item = albumMediaItemArgs.item,
            videoThumbnail = albumMediaItemArgs.videoThumbnail,
            onMediaItemMeasured = albumMediaItemArgs.onMediaItemMeasured,
            tileShape = tileShape,
        )
    }
}

@Composable
private fun BoxScope.AlbumMediaTypeBadge(mediaType: AlbumMediaTypeUi) {
    if (mediaType != AlbumMediaTypeUi.IMAGE) {
        Box(
            modifier =
                Modifier
                    .padding(ShippopotamusSpacing.s8)
                    .align(Alignment.BottomEnd)
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                        borderColor = enclaveBorderColor(),
                        withShadow = false,
                    ),
        ) {
            Icon(
                imageVector =
                    when (mediaType) {
                        AlbumMediaTypeUi.VIDEO -> Icons.Default.Videocam
                        else -> Icons.Default.MusicNote
                    },
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier =
                    Modifier
                        .padding(4.dp)
                        .size(16.dp),
            )
        }
    }
}

@Composable
private fun AlbumMediaTileContent(
    item: StudioMediaUi,
    videoThumbnail: Bitmap?,
    onMediaItemMeasured: (String, Float) -> Unit,
    tileShape: androidx.compose.ui.graphics.Shape,
) {
    if (item.isAwaitingDownload) {
        DownloadingTile(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(tileShape),
        )
    } else if (item.mediaType == AlbumMediaTypeUi.VIDEO) {
        VideoThumbnail(
            videoUri = item.localUri,
            thumbnail = videoThumbnail,
            contentDescription = item.prompt,
            onThumbnailMeasured = { aspectRatio ->
                onMediaItemMeasured(item.id, aspectRatio)
            },
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(tileShape),
        )
    } else if (item.mediaType == AlbumMediaTypeUi.MUSIC) {
        MusicPlaceholder(
            iconSize = 48.dp,
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(tileShape),
        )
    } else {
        AsyncImage(
            model = item.localUri,
            contentDescription = null,
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(tileShape),
            contentScale = ContentScale.Crop,
            onState = { state ->
                if (state is AsyncImagePainter.State.Success) {
                    val size = state.painter.intrinsicSize
                    if (size.width > 0 && size.height > 0) {
                        onMediaItemMeasured(item.id, size.width / size.height)
                    }
                }
            },
        )
    }
}

@Composable
private fun DownloadingTile(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier.background(EnclaveThemeAccessor.colors.surfaceSunken.copy(alpha = 0.4f)),
        contentAlignment = Alignment.Center,
    ) {
        EnclaveCircularProgressIndicator(
            modifier = Modifier.size(28.dp),
            strokeWidth = 2.5.dp,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}
