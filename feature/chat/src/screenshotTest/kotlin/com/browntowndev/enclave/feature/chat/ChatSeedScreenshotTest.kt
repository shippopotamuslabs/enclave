package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.components.messagebubble.MessageBubble

/** Seed goldens for :feature:chat — user bubble leaf (ENC-447). */
@PreviewTest
@Preview(name = "ChatSeed Tonal Light", showBackground = true)
@Composable
fun ChatSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ChatSeedBubble()
    }
}

@PreviewTest
@Preview(name = "ChatSeed Tonal Dark", showBackground = true)
@Composable
fun ChatSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ChatSeedBubble()
    }
}

@PreviewTest
@Preview(name = "ChatSeed Neo Light", showBackground = true)
@Composable
fun ChatSeedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatSeedBubble()
    }
}

@PreviewTest
@Preview(name = "ChatSeed Neo Dark", showBackground = true)
@Composable
fun ChatSeedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ChatSeedBubble()
    }
}

@Composable
private fun ChatSeedBubble() {
    MessageBubble(
        message =
            ChatMessage(
                id = MessageId("1"),
                chatId = ChatId("1"),
                role = MessageRole.User,
                content = ContentUi(text = "Hello!"),
                formattedTimestamp = "10:30 AM",
            ),
    )
}
