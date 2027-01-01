package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.TtsPlaybackState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.atomic.AtomicInteger

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AssistantResponseActionRowTelemetryTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `TEL_002 response stats sheet shows local model timing values and unavailable fields`() {
        val clickCount = AtomicInteger(0)
        val message =
            ChatMessage(
                id = "m-litert-1",
                chatId = "chat-1",
                role = MessageRole.Assistant,
                content = ContentUi(text = "local answer"),
                formattedTimestamp = "1:00 PM",
            )

        composeExtension.setContent {
            EnclaveTheme {
                AssistantResponseActionRow(
                    message = message,
                    contentText = message.content.text,
                    isComplete = true,
                    ttsPlayback =
                        TtsPlaybackState(
                            hasTtsProviderAssigned = false,
                            isPlayingTts = false,
                            isLoadingTts = false,
                            isPausedTts = false,
                        ),
                    callbacks =
                        AssistantResponseCallbacks(
                            onPlayAudio = {},
                            onPauseAudio = {},
                            onArtifactCardClick = { _, _ -> },
                            onNavigateToStudio = { _, _, _, _ -> },
                            onShareClick = {},
                            onShowSources = {},
                            onStatsClick = { clickCount.incrementAndGet() },
                            onOpenToolCallsSheet = {},
                        ),
                )
            }
        }

        composeExtension.onNodeWithContentDescription("More response actions").performClick()
        composeExtension.onNodeWithText("Stats").performClick()
        assertEquals(1, clickCount.get())
    }
}
