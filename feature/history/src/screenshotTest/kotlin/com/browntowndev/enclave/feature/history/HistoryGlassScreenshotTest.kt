package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.testing.EnclaveGlassBandsScene
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * ENC-425 glass chrome goldens for the history route, in two scenes:
 *
 * - [HistoryGlassScene]: the production top bar (`EnclaveAppBarChrome`
 *   wrapping `HistoryTopBar`, search field included) overlaid on colored
 *   bands registered as the haze source (ENC-423 pattern). The Tonal solid
 *   pair has no glass host (solid bar); the TonalGlass pair wraps the scene
 *   in `EnclaveGlassHost` so the bar glazes over the bands; the Neo pair is
 *   hosted too, pinning the spec carve-out (glass disabled, bar opaque).
 * - [HistoryScreenHostedSample]: the production `HistoryScreen` under
 *   `EnclaveGlassHost` (the ChatNavGraph wiring) with the preview chats,
 *   both families x Light/Dark — Tonal exercises the overlay seam (list as
 *   haze source, measured top clearance), Neo renders the solid in-flow bar.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "HistoryGlass Tonal Light", showBackground = true)
@Composable
fun HistoryGlassTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        HistoryGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "HistoryGlass Tonal Dark", showBackground = true)
@Composable
fun HistoryGlassTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        HistoryGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "HistoryGlass Neo Light", showBackground = true)
@Composable
fun HistoryGlassNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistoryGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "HistoryGlass Neo Dark", showBackground = true)
@Composable
fun HistoryGlassNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistoryGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "HistoryGlass Tonal Glass Light", showBackground = true)
@Composable
fun HistoryGlassTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        HistoryGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "HistoryGlass Tonal Glass Dark", showBackground = true)
@Composable
fun HistoryGlassTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        HistoryGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "HistoryScreen Tonal Light", showBackground = true)
@Composable
fun HistoryScreenHostedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        HistoryScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "HistoryScreen Tonal Dark", showBackground = true)
@Composable
fun HistoryScreenHostedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        HistoryScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "HistoryScreen Neo Light", showBackground = true)
@Composable
fun HistoryScreenHostedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistoryScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "HistoryScreen Neo Dark", showBackground = true)
@Composable
fun HistoryScreenHostedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistoryScreenHostedSample()
    }
}

@Composable
private fun HistoryGlassScene(useHost: Boolean) {
    EnclaveGlassBandsScene(
        width = 360.dp,
        height = 520.dp,
        bandHeights = listOf(174.dp, 174.dp, 172.dp),
        useHost = useHost,
    ) {
        EnclaveAppBarChrome {
            HistoryTopBar(
                searchQuery = "vault",
                onSearchQueryChange = {},
                onBackClick = {},
                onSettingsClick = {},
            )
        }
    }
}

@Composable
private fun HistoryScreenHostedSample() {
    EnclaveGlassHost {
        Box(modifier = Modifier.width(360.dp).height(640.dp)) {
            HistoryScreen(
                uiState = HistoryPreviewData.loadedUiState,
                searchQuery = "vault",
                onSearchQueryChange = {},
                onBackClick = {},
                onChatClick = {},
                onNewChatClick = {},
                onStudioClick = {},
                onGalleryClick = {},
                onDeleteChat = {},
                onRenameChat = { _, _ -> },
                onPinChat = {},
                onUnpinChat = {},
                onSettingsClick = {},
            )
        }
    }
}
