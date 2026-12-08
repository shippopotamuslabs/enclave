package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.FullscreenMediaViewer
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.config.MediaCapability

/**
 * Fullscreen media viewer / player chrome goldens (ENC-442): the production
 * [FullscreenMediaViewer] over its spec `mediaStage` ground with the default
 * image, video, and audio slots (each on-media icon tinted from the spec
 * `onMedia` role) in both families x Light + Dark. The stage and on-media
 * roles are true black / white in every family and mode (the sanctioned
 * media exception, UI_DESIGN_SPEC §1.4.1), so the bands render identically
 * apart from the surrounding spec surface; the family-specific audio accent
 * lives on the live player chrome, which the preview placeholders stand in
 * for here.
 */

@Composable
private fun ViewerBand(
    mediaType: MediaCapability,
    localUri: String,
    contentDescription: String,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(240.dp),
    ) {
        FullscreenMediaViewer(
            localUri = localUri,
            mediaType = mediaType,
            contentDescription = contentDescription,
        )
    }
}

@Composable
private fun ViewerScene() {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.spec.colors.surfaceBase)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ViewerBand(
            mediaType = MediaCapability.IMAGE,
            localUri = "file:///preview-image.png",
            contentDescription = "Preview image",
        )
        ViewerBand(
            mediaType = MediaCapability.VIDEO,
            localUri = "file:///preview-video.mp4",
            contentDescription = "Preview video",
        )
        ViewerBand(
            mediaType = MediaCapability.MUSIC,
            localUri = "file:///preview-audio.mp3",
            contentDescription = "Preview audio",
        )
    }
}

@PreviewTest
@Preview(name = "MediaViewer Tonal Light", showBackground = true)
@Composable
fun MediaViewerTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ViewerScene()
    }
}

@PreviewTest
@Preview(name = "MediaViewer Tonal Dark", showBackground = true)
@Composable
fun MediaViewerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ViewerScene()
    }
}

@PreviewTest
@Preview(name = "MediaViewer Neo Light", showBackground = true)
@Composable
fun MediaViewerNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ViewerScene()
    }
}

@PreviewTest
@Preview(name = "MediaViewer Neo Dark", showBackground = true)
@Composable
fun MediaViewerNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ViewerScene()
    }
}
