package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.components.InputBar
import com.browntowndev.enclave.feature.chat.components.PendingSteerChip

/**
 * Goldens for the ENC-1210 steering composer states: generating with an
 * empty field (Stop trailing action), generating with text entered
 * (send-to-steer trailing action), and the pending steer chip above the
 * composer. The ENC-1266 long-text chip previews pin the chip's 60dp text
 * cap with scroll for steer text that overflows the cap. Samples render
 * the production [InputBar] with production parameter combinations; the
 * chip sample mirrors the production `pendingSteer` slot wiring in
 * ChatScreenPart2.
 */
@PreviewTest
@Preview(name = "ChatSteerGeneratingStop Tonal Light", showBackground = true)
@Composable
fun ChatSteerGeneratingStopTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatSteerSample(inputText = "")
    }
}

@PreviewTest
@Preview(name = "ChatSteerGeneratingStop Tonal Dark", showBackground = true)
@Composable
fun ChatSteerGeneratingStopTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatSteerSample(inputText = "")
    }
}

@PreviewTest
@Preview(name = "ChatSteerGeneratingText Tonal Light", showBackground = true)
@Composable
fun ChatSteerGeneratingTextTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatSteerSample(inputText = "Use the blue theme instead")
    }
}

@PreviewTest
@Preview(name = "ChatSteerGeneratingText Tonal Dark", showBackground = true)
@Composable
fun ChatSteerGeneratingTextTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatSteerSample(inputText = "Use the blue theme instead")
    }
}

@PreviewTest
@Preview(name = "ChatSteerPendingChip Tonal Light", showBackground = true)
@Composable
fun ChatSteerPendingChipTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatSteerSample(inputText = "", showPendingChip = true)
    }
}

@PreviewTest
@Preview(name = "ChatSteerPendingChip Tonal Dark", showBackground = true)
@Composable
fun ChatSteerPendingChipTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatSteerSample(inputText = "", showPendingChip = true)
    }
}

@PreviewTest
@Preview(name = "ChatSteerPendingChipLongText Tonal Light", showBackground = true)
@Composable
fun ChatSteerPendingChipLongTextTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatSteerSample(
            inputText = "",
            showPendingChip = true,
            pendingChipText = LongPendingSteerText,
        )
    }
}

@PreviewTest
@Preview(name = "ChatSteerPendingChipLongText Tonal Dark", showBackground = true)
@Composable
fun ChatSteerPendingChipLongTextTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatSteerSample(
            inputText = "",
            showPendingChip = true,
            pendingChipText = LongPendingSteerText,
        )
    }
}

private const val LongPendingSteerText =
    "Use the blue theme instead, keep the peach accent, simplify the header, " +
        "and check the contrast on the input bar before you rebuild the layout"

@Composable
private fun ChatSteerSample(
    inputText: String,
    showPendingChip: Boolean = false,
    pendingChipText: String = "Use the blue theme instead",
) {
    Box(modifier = Modifier.width(360.dp), contentAlignment = Alignment.BottomCenter) {
        InputBar(
            modifier = Modifier.fillMaxWidth(),
            inputText = inputText,
            speechState = ChatSpeechStateUi.Idle,
            selectedImageUris = emptyList(),
            selectedFileName = null,
            isPhotoAttachmentEnabled = true,
            photoAttachmentMaxItems = 1,
            photoAttachmentDisabledReason = null,
            isGenerating = true,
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
            pendingSteer =
                if (showPendingChip) {
                    { PendingSteerChip(text = pendingChipText, onEdit = {}, onRemove = {}) }
                } else {
                    null
                },
        )
    }
}
