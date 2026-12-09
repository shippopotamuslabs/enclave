package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.FullscreenMediaViewerPreviewContent
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Fullscreen media viewer / player chrome goldens (ENC-442): the production
 * [com.browntowndev.enclave.core.ui.component.FullscreenMediaViewer] over its spec `mediaStage` ground with the default
 * image, video, and audio slots (each on-media icon tinted from the spec
 * `onMedia` role) in both families x Light + Dark. The stage and on-media
 * roles are true black / white in every family and mode (the sanctioned
 * media exception, UI_DESIGN_SPEC §1.4.1), so the bands render identically
 * apart from the surrounding spec surface; the family-specific audio accent
 * lives on the live player chrome, which the preview placeholders stand in
 * for here.
 */

@PreviewTest
@Preview(name = "MediaViewer Tonal Light", showBackground = true)
@Composable
fun MediaViewerTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        FullscreenMediaViewerPreviewContent(bandHeight = 240.dp, includeAudio = true)
    }
}

@PreviewTest
@Preview(name = "MediaViewer Tonal Dark", showBackground = true)
@Composable
fun MediaViewerTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        FullscreenMediaViewerPreviewContent(bandHeight = 240.dp, includeAudio = true)
    }
}

@PreviewTest
@Preview(name = "MediaViewer Neo Light", showBackground = true)
@Composable
fun MediaViewerNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        FullscreenMediaViewerPreviewContent(bandHeight = 240.dp, includeAudio = true)
    }
}

@PreviewTest
@Preview(name = "MediaViewer Neo Dark", showBackground = true)
@Composable
fun MediaViewerNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        FullscreenMediaViewerPreviewContent(bandHeight = 240.dp, includeAudio = true)
    }
}
