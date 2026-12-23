package com.browntowndev.enclave.core.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun FullscreenMediaViewer(
    localUri: String,
    mediaType: AlbumMediaTypeUi,
    contentDescription: String,
    modifier: Modifier = Modifier,
    videoContent: @Composable (String, String, Modifier) -> Unit = { uri, description, videoModifier ->
        VideoPlayer(
            localUri = uri,
            contentDescription = description,
            modifier = videoModifier,
        )
    },
    audioContent: @Composable (String, String, Modifier) -> Unit = { uri, description, audioModifier ->
        AudioPlayer(
            localUri = uri,
            contentDescription = description,
            modifier = audioModifier,
        )
    },
    imageContent: @Composable (String, String, Modifier) -> Unit = { uri, description, imageModifier ->
        if (LocalInspectionMode.current) {
            MediaPreviewPlaceholder(
                contentDescription = description,
                icon = Icons.Default.Image,
                modifier = imageModifier,
            )
        } else {
            val imageState = rememberZoomableImageState()
            ZoomableAsyncImage(
                model = uri,
                contentDescription = description,
                state = imageState,
                modifier = imageModifier,
                contentScale = ContentScale.Fit,
            )
        }
    },
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.mediaStage)
                .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        when (mediaType) {
            AlbumMediaTypeUi.IMAGE ->
                imageContent(
                    localUri,
                    contentDescription,
                    Modifier.fillMaxSize(),
                )

            AlbumMediaTypeUi.VIDEO ->
                videoContent(
                    localUri,
                    contentDescription,
                    Modifier.fillMaxSize(),
                )

            AlbumMediaTypeUi.MUSIC ->
                audioContent(
                    localUri,
                    contentDescription,
                    Modifier.fillMaxSize(),
                )
        }
    }
}

@Preview(name = "Fullscreen media light", showBackground = true)
@Composable
private fun FullscreenMediaViewerLightPreview() {
    EnclaveTheme(darkTheme = false) {
        FullscreenMediaViewerPreviewContent()
    }
}

@Preview(name = "Fullscreen media dark", showBackground = true)
@Composable
private fun FullscreenMediaViewerDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        FullscreenMediaViewerPreviewContent()
    }
}

@Composable
internal fun FullscreenMediaViewerPreviewContent(
    bandHeight: Dp = 280.dp,
    includeAudio: Boolean = false,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(bandHeight),
        ) {
            FullscreenMediaViewer(
                localUri = "file:///preview-image.png",
                mediaType = AlbumMediaTypeUi.IMAGE,
                contentDescription = "Preview image",
                videoContent = { _, _, _ -> Unit },
            )
        }

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(bandHeight),
        ) {
            FullscreenMediaViewer(
                localUri = "file:///preview-video.mp4",
                mediaType = AlbumMediaTypeUi.VIDEO,
                contentDescription = "Preview video",
                videoContent = { _, description, modifier ->
                    MediaPreviewPlaceholder(
                        contentDescription = description,
                        icon = Icons.Default.Movie,
                        modifier = modifier,
                    )
                },
            )
        }

        if (includeAudio) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(bandHeight),
            ) {
                FullscreenMediaViewer(
                    localUri = "file:///preview-audio.mp3",
                    mediaType = AlbumMediaTypeUi.MUSIC,
                    contentDescription = "Preview audio",
                )
            }
        }
    }
}
