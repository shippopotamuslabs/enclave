package com.browntowndev.enclave.core.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.util.loadVideoFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun VideoThumbnail(
    videoUri: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    thumbnail: Bitmap? = null,
    onThumbnailMeasured: ((Float) -> Unit)? = null,
) {
    val context = LocalContext.current
    val loadedBitmap by produceState<Bitmap?>(initialValue = null, key1 = videoUri) {
        if (videoUri != null && thumbnail == null) {
            value =
                withContext(Dispatchers.IO) {
                    loadVideoFrame(videoUri, context)
                }
        }
    }

    val displayBitmap = thumbnail ?: loadedBitmap

    if (displayBitmap != null) {
        LaunchedEffect(displayBitmap.width, displayBitmap.height) {
            if (displayBitmap.width > 0 && displayBitmap.height > 0) {
                onThumbnailMeasured?.invoke(displayBitmap.width.toFloat() / displayBitmap.height.toFloat())
            }
        }
        Image(
            bitmap = displayBitmap.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Crop,
        )
    } else {
        val shimmer =
            rememberEnclaveShimmer(
                baseColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                highlightColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                label = "video_shimmer",
            )

        Box(
            modifier =
                modifier
                    .background(Color.Black)
                    .shimmerEffect(
                        progressState = shimmer.progressState,
                        baseColor = shimmer.baseColor,
                        highlightColor = shimmer.highlightColor,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = contentDescription,
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}
