package com.browntowndev.enclave.feature.chat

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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import com.browntowndev.enclave.feature.chat.components.InputBar
import dev.chrisbanes.haze.hazeSource

/**
 * Both-family goldens for the migrated chat input bar (ENC-419): the §3
 * locked shape now comes from `EnclaveThemeAccessor.shapes.inputBarShape`.
 * The TonalGlass pair wraps the bar in `EnclaveGlassHost` over colored
 * bands registered as the haze source (mirroring :core:presentation:ui ENC-421); under
 * Neo the spec glass is disabled, so the Neo solid goldens also cover the
 * hosted case.
 */
@PreviewTest
@Preview(name = "ChatInputBar Tonal Light", showBackground = true)
@Composable
fun ChatInputBarTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatInputBarSample()
    }
}

@PreviewTest
@Preview(name = "ChatInputBar Tonal Dark", showBackground = true)
@Composable
fun ChatInputBarTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatInputBarSample()
    }
}

@PreviewTest
@Preview(name = "ChatInputBar Neo Light", showBackground = true)
@Composable
fun ChatInputBarNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatInputBarSample()
    }
}

@PreviewTest
@Preview(name = "ChatInputBar Neo Dark", showBackground = true)
@Composable
fun ChatInputBarNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatInputBarSample()
    }
}

@PreviewTest
@Preview(name = "ChatInputBar Tonal Glass Light", showBackground = true)
@Composable
fun ChatInputBarTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatInputBarGlassSample()
    }
}

@PreviewTest
@Preview(name = "ChatInputBar Tonal Glass Dark", showBackground = true)
@Composable
fun ChatInputBarTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatInputBarGlassSample()
    }
}

@Composable
private fun ChatInputBarSample() {
    Box(modifier = Modifier.width(360.dp), contentAlignment = Alignment.BottomCenter) {
        ChatInputBarContent()
    }
}

@Composable
private fun ChatInputBarGlassSample() {
    EnclaveGlassHost {
        Box(modifier = Modifier.width(360.dp).height(340.dp)) {
            val hazeState = rememberGlassHazeState()
            ChatGlassBands(
                modifier =
                    Modifier.then(if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier),
                bandHeights = listOf(110.dp, 110.dp, 120.dp),
            )
            Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                ChatInputBarContent()
            }
        }
    }
}

private val ChatGlassBandColors =
    listOf(
        Color(0xFFE5484D),
        Color(0xFF3E63DD),
        Color(0xFF30A46C),
    )

@Composable
internal fun ChatGlassBands(
    modifier: Modifier = Modifier,
    bandHeights: List<Dp>,
) {
    Column(modifier = modifier.fillMaxSize()) {
        bandHeights.forEachIndexed { index, bandHeight ->
            Box(Modifier.fillMaxWidth().height(bandHeight).background(ChatGlassBandColors[index]))
        }
    }
}

@Composable
internal fun ChatInputBarContent(selectedFileName: String? = "test_file.txt") {
    InputBar(
        modifier = Modifier.fillMaxWidth(),
        inputText = "Hello World",
        speechState = ChatSpeechStateUi.Idle,
        selectedImageUris = emptyList(),
        selectedFileName = selectedFileName,
        isPhotoAttachmentEnabled = true,
        photoAttachmentMaxItems = 1,
        photoAttachmentDisabledReason = null,
        isGenerating = false,
        canStop = true,
        isGlobalInferenceBlocked = false,
        isLiveVoiceEnabled = true,
        onInputChange = {},
        onSend = {},
        onStopGenerating = {},
        onImageAttach = {},
        onFileAttach = {},
        onClearImage = {},
        onClearFile = {},
        onMicClick = {},
        onLiveVoiceClick = {},
    )
}
