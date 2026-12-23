package com.browntowndev.enclave.core.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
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
        // Level-triggered: fires after every recomposition, so receivers must
        // dedup unchanged ratios themselves (GalleryViewModel does).
        SideEffect {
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
        val spec = EnclaveThemeAccessor.spec
        val shimmer =
            rememberEnclaveShimmer(
                baseColor = spec.colors.textPrimary.copy(alpha = 0.06f),
                highlightColor = spec.colors.textPrimary.copy(alpha = 0.16f),
                label = "video_shimmer",
            )

        Box(
            modifier =
                modifier
                    .background(spec.colors.mediaStage)
                    .shimmerEffect(shimmer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = contentDescription,
                tint = spec.colors.onMedia.copy(alpha = 0.7f),
                modifier = Modifier.size(32.dp),
            )
        }
    }
}
