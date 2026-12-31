package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * A standardized thumbnail for image or video attachments in an input bar.
 */
@Composable
fun UniversalImageAttachment(
    uri: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    isVideo: Boolean = false,
) {
    Box(
        modifier =
            modifier
                .size(80.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (isVideo) {
            VideoThumbnail(
                videoUri = uri,
                contentDescription = contentDescription ?: "Reference video thumbnail",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = uri,
                contentDescription = contentDescription ?: "Attached image preview",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }

        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = CircleShape,
            modifier =
                Modifier
                    .padding(4.dp)
                    .size(24.dp)
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Clear attachment",
                tint = Color.White,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}
