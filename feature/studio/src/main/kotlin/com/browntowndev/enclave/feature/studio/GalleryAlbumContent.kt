package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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

@Composable
internal fun AlbumGrid(
    albums: List<GalleryAlbumUi>,
    selectedAlbumIds: Set<String>,
    videoThumbnails: Map<String, Bitmap?>,
    onAlbumClick: (String) -> Unit,
    onAlbumSelectionToggled: (String) -> Unit,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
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
        items(
            items = albums,
            key = { album -> album.id },
        ) { album ->
            AlbumCard(
                album = album,
                isSelected = album.id in selectedAlbumIds,
                selectionModeActive = selectedAlbumIds.isNotEmpty(),
                videoThumbnails = videoThumbnails,
                onClick = { onAlbumClick(album.id) },
                onSelectionToggled = { onAlbumSelectionToggled(album.id) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(
    album: GalleryAlbumUi,
    isSelected: Boolean,
    selectionModeActive: Boolean,
    videoThumbnails: Map<String, Bitmap?>,
    onClick: () -> Unit,
    onSelectionToggled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val padding by animateDpAsState(
        targetValue = if (isSelected) ShippopotamusSpacing.s12 else 0.dp,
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
                    onClick = onClick,
                    onLongClick = onSelectionToggled,
                ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(coverShape),
        ) {
            AlbumCover(
                items = album.coverItems,
                videoThumbnails = videoThumbnails,
                modifier = Modifier.fillMaxWidth(),
            )
            if (selectionModeActive) {
                EnclaveSelectionMark(
                    selected = isSelected,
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
                text = album.name,
                style = EnclaveThemeAccessor.spec.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${album.itemCount} ${if (album.itemCount == 1) "item" else "items"}",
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

@Composable
internal fun AlbumItemGrid(
    album: GalleryAlbumUi,
    selectedMediaItemIds: Set<String>,
    videoThumbnails: Map<String, Bitmap?>,
    onMediaItemMeasured: (String, Float) -> Unit,
    onMediaItemClick: (String) -> Unit,
    onMediaItemSelectionToggled: (String) -> Unit,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    if (album.items.isEmpty()) {
        EmptyAlbumContent(modifier = modifier.fillMaxSize())
        return
    }

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(ALBUM_GRID_COLUMNS),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding),
    ) {
        items(
            items = album.items,
            key = { item -> item.id },
            contentType = { "media_item" },
        ) { item ->
            AlbumMediaItem(
                item = item,
                isSelected = item.id in selectedMediaItemIds,
                selectionModeActive = selectedMediaItemIds.isNotEmpty(),
                videoThumbnail = videoThumbnails[item.id],
                onMediaItemMeasured = onMediaItemMeasured,
                onClick = { onMediaItemClick(item.id) },
                onSelectionToggled = { onMediaItemSelectionToggled(item.id) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumMediaItem(
    item: StudioMediaUi,
    isSelected: Boolean,
    selectionModeActive: Boolean,
    videoThumbnail: Bitmap?,
    onMediaItemMeasured: (String, Float) -> Unit,
    onClick: () -> Unit,
    onSelectionToggled: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
                .fillMaxWidth()
                .aspectRatio(item.aspectRatio ?: 1.0f)
                .combinedClickable(
                    onClick = {
                        if (selectionModeActive) {
                            onSelectionToggled()
                        } else {
                            onClick()
                        }
                    },
                    onLongClick = {
                        onSelectionToggled()
                    },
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
        if (item.mediaType != AlbumMediaTypeUi.IMAGE) {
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
                        when (item.mediaType) {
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

        if (selectionModeActive) {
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
