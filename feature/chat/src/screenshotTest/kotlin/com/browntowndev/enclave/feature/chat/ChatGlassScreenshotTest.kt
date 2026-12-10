package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

/**
 * ENC-423 glass chrome goldens for the chat route, in two scenes:
 *
 * - [ChatGlassScene]: the production `ChatTopBar` and `InputBar` overlaid on
 *   colored bands registered as the haze source (ENC-421 pattern). The Tonal
 *   solid pair has no glass host (in-flow solid bars); the TonalGlass pair
 *   wraps the scene in `EnclaveGlassHost` so both bars glaze over the bands;
 *   the Neo pair is hosted too, pinning the spec carve-out (glass disabled,
 *   bars stay opaque).
 * - [ChatScreenSample] (hosted): the production `ChatScreen` under
 *   `EnclaveGlassHost` (the ChatNavGraph wiring) with two messages, both
 *   families x Light/Dark — Tonal exercises the overlay seam (list as haze
 *   source, measured top clearance), Neo renders the solid in-flow bar.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "ChatGlass Tonal Light", showBackground = true)
@Composable
fun ChatGlassTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Tonal Dark", showBackground = true)
@Composable
fun ChatGlassTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Neo Light", showBackground = true)
@Composable
fun ChatGlassNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Neo Dark", showBackground = true)
@Composable
fun ChatGlassNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Tonal Glass Light", showBackground = true)
@Composable
fun ChatGlassTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatGlass Tonal Glass Dark", showBackground = true)
@Composable
fun ChatGlassTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "ChatScreen Tonal Light", showBackground = true)
@Composable
fun ChatScreenHostedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = false,
                    secondMessageText = "Show me the glass top bar",
                ),
            useHost = true,
        )
    }
}

@PreviewTest
@Preview(name = "ChatScreen Tonal Dark", showBackground = true)
@Composable
fun ChatScreenHostedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = false,
                    secondMessageText = "Show me the glass top bar",
                ),
            useHost = true,
        )
    }
}

@PreviewTest
@Preview(name = "ChatScreen Neo Light", showBackground = true)
@Composable
fun ChatScreenHostedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = false,
                    secondMessageText = "Show me the glass top bar",
                ),
            useHost = true,
        )
    }
}

@PreviewTest
@Preview(name = "ChatScreen Neo Dark", showBackground = true)
@Composable
fun ChatScreenHostedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatScreenSample(
            uiState =
                chatScreenSampleState(
                    isReadOnly = false,
                    secondMessageText = "Show me the glass top bar",
                ),
            useHost = true,
        )
    }
}

@Composable
private fun ChatGlassScene(useHost: Boolean) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(360.dp).height(520.dp)) {
            val hazeState = if (useHost) rememberGlassHazeState() else null
            ChatGlassBands(
                modifier =
                    Modifier.then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier),
                bandHeights = listOf(174.dp, 174.dp, 172.dp),
            )
            Column(modifier = Modifier.fillMaxSize()) {
                ChatTopBar(
                    selectedMode = ChatModeUi.FAST,
                    selectedModeModelName = "Gemma 4 E4B",
                    onMenuClick = {},
                    onNewChatClick = {},
                )
                Spacer(modifier = Modifier.weight(1f))
                ChatInputBarContent(selectedFileName = null)
            }
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}
