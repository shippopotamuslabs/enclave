package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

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
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(360.dp).height(520.dp)) {
            val hazeState = if (useHost) rememberGlassHazeState() else null
            HistoryGlassBands(
                modifier =
                    Modifier.then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier),
                bandHeights = listOf(174.dp, 174.dp, 172.dp),
            )
            Column(modifier = Modifier.fillMaxSize()) {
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
    }
    if (useHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}

private val HistoryGlassBandColors =
    listOf(
        Color(0xFFE5484D),
        Color(0xFF3E63DD),
        Color(0xFF30A46C),
    )

@Composable
private fun HistoryGlassBands(
    modifier: Modifier = Modifier,
    bandHeights: List<androidx.compose.ui.unit.Dp>,
) {
    Column(modifier = modifier.fillMaxSize()) {
        bandHeights.forEachIndexed { index, bandHeight ->
            Box(Modifier.fillMaxWidth().height(bandHeight).background(HistoryGlassBandColors[index]))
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
