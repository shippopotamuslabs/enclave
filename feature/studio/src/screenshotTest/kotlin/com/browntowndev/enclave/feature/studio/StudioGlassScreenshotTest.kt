package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

/**
 * Glass chrome goldens for the Studio top bar (ENC-426), in three scenes over
 * colored bands registered as the haze source (ENC-423/425 pattern): the
 * Tonal solid pair has no glass host (solid bar); the TonalGlass pair wraps
 * the scene in `EnclaveGlassHost` so the production `StudioTopBar`
 * (via `EnclaveAppBarChrome`) glazes over the bands; the Neo pair is hosted
 * too, pinning the spec carve-out (glass disabled, bar opaque).
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */
@PreviewTest
@Preview(name = "StudioGlass Tonal Light", showBackground = true)
@Composable
fun StudioGlassTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        StudioGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "StudioGlass Tonal Dark", showBackground = true)
@Composable
fun StudioGlassTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        StudioGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "StudioGlass Neo Light", showBackground = true)
@Composable
fun StudioGlassNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        StudioGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "StudioGlass Neo Dark", showBackground = true)
@Composable
fun StudioGlassNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        StudioGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "StudioGlass Tonal Glass Light", showBackground = true)
@Composable
fun StudioGlassTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        StudioGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "StudioGlass Tonal Glass Dark", showBackground = true)
@Composable
fun StudioGlassTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        StudioGlassScene(useHost = true)
    }
}

@Composable
private fun StudioGlassScene(useHost: Boolean) {
    if (useHost) {
        EnclaveGlassHost {
            StudioGlassBands()
        }
    } else {
        StudioGlassBands()
    }
}

@Composable
private fun StudioGlassBands() {
    Box(modifier = Modifier.width(360.dp).height(340.dp)) {
        val hazeState = rememberGlassHazeState()
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier),
        ) {
            Box(Modifier.fillMaxWidth().height(110.dp).background(Color(0xFFE5484D)))
            Box(Modifier.fillMaxWidth().height(110.dp).background(Color(0xFF3E63DD)))
            Box(Modifier.fillMaxWidth().height(120.dp).background(Color(0xFF30A46C)))
        }
        Box(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
            StudioTopBar(
                selectedCount = 0,
                mediaType = StudioMediaTypeUi.IMAGE,
                activeModelDisplayName = "Gemma 4",
                isSettingsOpen = false,
                onMediaTypeClick = {},
                onClearSelection = {},
                onSaveClick = {},
                onShareClick = {},
                onNavigateToHistory = {},
                onNavigateToGallery = {},
            )
        }
    }
}
