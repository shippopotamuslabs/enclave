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
import coil3.compose.SubcomposeAsyncImage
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
                args =
                    AlbumMeasuredImageArgs(
                        model = previewUri,
                        fallbackModel = item.localUri,
                        contentDescription = item.prompt,
                        itemId = item.id,
                        tileShape = tileShape,
                    ),
                onMediaItemMeasured = onMediaItemMeasured,
            )
        }

        else -> {
            AlbumMeasuredAsyncImage(
                args =
                    AlbumMeasuredImageArgs(
                        model = previewUri ?: item.localUri,
                        fallbackModel = item.localUri,
                        contentDescription = null,
                        itemId = item.id,
                        tileShape = tileShape,
                    ),
                onMediaItemMeasured = onMediaItemMeasured,
            )
        }
    }
}

private data class AlbumMeasuredImageArgs(
    val model: Any?,
    val fallbackModel: Any?,
    val contentDescription: String?,
    val itemId: String,
    val tileShape: androidx.compose.ui.graphics.Shape,
)

@Composable
private fun AlbumMeasuredAsyncImage(
    args: AlbumMeasuredImageArgs,
    onMediaItemMeasured: (String, Float) -> Unit,
) {
    fun measure(state: AsyncImagePainter.State) {
        if (state is AsyncImagePainter.State.Success) {
            val size = state.painter.intrinsicSize
            if (size.width > 0 && size.height > 0) {
                onMediaItemMeasured(args.itemId, size.width / size.height)
            }
        }
    }
    // A missing/corrupt preview asset falls back to the primary file instead
    // of leaving a blank tile that never measures.
    SubcomposeAsyncImage(
        model = args.model,
        contentDescription = args.contentDescription,
        modifier =
            Modifier
                .fillMaxSize()
                .clip(args.tileShape),
        contentScale = ContentScale.Crop,
        onSuccess = { state -> measure(state) },
        error = {
            AsyncImage(
                model = args.fallbackModel,
                contentDescription = args.contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onState = { state -> measure(state) },
            )
        },
    )
}
