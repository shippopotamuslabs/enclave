package com.browntowndev.enclave.feature.studio

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.browntowndev.enclave.core.ui.component.VideoThumbnail
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi

@Composable
internal fun AlbumMediaTileContent(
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
    } else if (item.mediaType == AlbumMediaTypeUi.MUSIC) {
        MusicPlaceholder(
            iconSize = 48.dp,
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(tileShape),
        )
    } else {
        AlbumMediaTileVisual(
            item = item,
            videoThumbnail = videoThumbnail,
            onMediaItemMeasured = onMediaItemMeasured,
            tileShape = tileShape,
        )
    }
}

@Composable
private fun AlbumMediaTileVisual(
    item: StudioMediaUi,
    videoThumbnail: Bitmap?,
    onMediaItemMeasured: (String, Float) -> Unit,
    tileShape: androidx.compose.ui.graphics.Shape,
) {
    // ENC-1089: a stored preview asset is the tile (video frame or image);
    // legacy items without one keep the frame-extraction fallback.
    val previewUri = item.previewUri
    when {
        item.mediaType == AlbumMediaTypeUi.VIDEO && previewUri == null -> {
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
        }

        item.mediaType == AlbumMediaTypeUi.VIDEO -> {
            AlbumMeasuredAsyncImage(
                model = previewUri,
                contentDescription = item.prompt,
                itemId = item.id,
                onMediaItemMeasured = onMediaItemMeasured,
                tileShape = tileShape,
            )
        }

        else -> {
            AlbumMeasuredAsyncImage(
                model = previewUri ?: item.localUri,
                contentDescription = null,
                itemId = item.id,
                onMediaItemMeasured = onMediaItemMeasured,
                tileShape = tileShape,
            )
        }
    }
}

@Composable
private fun AlbumMeasuredAsyncImage(
    model: Any?,
    contentDescription: String?,
    itemId: String,
    onMediaItemMeasured: (String, Float) -> Unit,
    tileShape: androidx.compose.ui.graphics.Shape,
) {
    AsyncImage(
        model = model,
        contentDescription = contentDescription,
        modifier =
            Modifier
                .fillMaxSize()
                .clip(tileShape),
        contentScale = ContentScale.Crop,
        onState = { state ->
            if (state is AsyncImagePainter.State.Success) {
                val size = state.painter.intrinsicSize
                if (size.width > 0 && size.height > 0) {
                    onMediaItemMeasured(itemId, size.width / size.height)
                }
            }
        },
    )
}
