package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.AudioPlayerChromePreviewContent
import com.browntowndev.enclave.core.ui.component.VideoPlayerChromePreviewContent
import com.browntowndev.enclave.core.ui.component.VideoThumbnail

/**
 * Media player chrome goldens (ENC-1048): the production audio content
 * column, video play/pause + mute controls, and the video-thumbnail
 * loading placeholder, each staged over the spec `mediaStage` ground
 * (`onMedia` glyphs) in Tonal Light + Dark. The live players need an
 * ExoPlayer, so these stage the chrome helpers directly; the public
 * players' preview-mode placeholders are already covered by
 * [FullscreenMediaViewerScreenshotTest].
 */
@PreviewTest
@Preview(name = "AudioPlayerChrome Tonal Light", showBackground = true)
@Composable
fun AudioPlayerChromeTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        AudioPlayerChromePreviewContent()
    }
}

@PreviewTest
@Preview(name = "AudioPlayerChrome Tonal Dark", showBackground = true)
@Composable
fun AudioPlayerChromeTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        AudioPlayerChromePreviewContent()
    }
}

@PreviewTest
@Preview(name = "VideoPlayerChrome Tonal Light", showBackground = true)
@Composable
fun VideoPlayerChromeTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        VideoPlayerChromePreviewContent()
    }
}

@PreviewTest
@Preview(name = "VideoPlayerChrome Tonal Dark", showBackground = true)
@Composable
fun VideoPlayerChromeTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        VideoPlayerChromePreviewContent()
    }
}

@PreviewTest
@Preview(name = "VideoThumbnail Tonal Light", showBackground = true)
@Composable
fun VideoThumbnailTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        VideoThumbnail(
            videoUri = null,
            contentDescription = "Preview video",
            modifier = Modifier.size(320.dp, 240.dp),
        )
    }
}

@PreviewTest
@Preview(name = "VideoThumbnail Tonal Dark", showBackground = true)
@Composable
fun VideoThumbnailTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        VideoThumbnail(
            videoUri = null,
            contentDescription = "Preview video",
            modifier = Modifier.size(320.dp, 240.dp),
        )
    }
}
