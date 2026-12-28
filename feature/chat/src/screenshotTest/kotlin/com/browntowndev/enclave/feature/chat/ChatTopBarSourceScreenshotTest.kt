package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * ENC-593 goldens: the header source badge next to the model name in
 * [ChatTopBar] — green "Local" chip, amber "BYOK" chip, and the bare 16dp
 * Enclave logo mark for Enclave Cloud (no pill, no text), in Tonal Light
 * and Dark so chip contrast is pinned in both modes.
 */
@Composable
private fun ChatTopBarSourceSample(
    modelName: String,
    source: ChatModelSourceUi,
) {
    Box(modifier = Modifier.width(360.dp)) {
        ChatTopBar(
            selectedMode = ChatModeUi.DEFAULT,
            selectedModeModelName = modelName,
            selectedModeSource = source,
            onMenuClick = {},
            onNewChatClick = {},
        )
    }
}

@PreviewTest
@Preview(name = "ChatTopBar Source Local Tonal Light", showBackground = true)
@Composable
fun ChatTopBarSourceLocalTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatTopBarSourceSample(modelName = "Gemma 4 E4B", source = ChatModelSourceUi.LOCAL)
    }
}

@PreviewTest
@Preview(name = "ChatTopBar Source Local Tonal Dark", showBackground = true)
@Composable
fun ChatTopBarSourceLocalTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatTopBarSourceSample(modelName = "Gemma 4 E4B", source = ChatModelSourceUi.LOCAL)
    }
}

@PreviewTest
@Preview(name = "ChatTopBar Source BYOK Tonal Light", showBackground = true)
@Composable
fun ChatTopBarSourceByokTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatTopBarSourceSample(modelName = "GPT-4o", source = ChatModelSourceUi.BYOK)
    }
}

@PreviewTest
@Preview(name = "ChatTopBar Source BYOK Tonal Dark", showBackground = true)
@Composable
fun ChatTopBarSourceByokTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatTopBarSourceSample(modelName = "GPT-4o", source = ChatModelSourceUi.BYOK)
    }
}

@PreviewTest
@Preview(name = "ChatTopBar Source Enclave Cloud Tonal Light", showBackground = true)
@Composable
fun ChatTopBarSourceEnclaveCloudTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ChatTopBarSourceSample(modelName = "Sonnet 4.5", source = ChatModelSourceUi.ENCLAVE_CLOUD)
    }
}

@PreviewTest
@Preview(name = "ChatTopBar Source Enclave Cloud Tonal Dark", showBackground = true)
@Composable
fun ChatTopBarSourceEnclaveCloudTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ChatTopBarSourceSample(modelName = "Sonnet 4.5", source = ChatModelSourceUi.ENCLAVE_CLOUD)
    }
}
