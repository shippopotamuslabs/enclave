package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.TtsPlaybackState
import com.browntowndev.enclave.feature.chat.WebSearchSourceUi
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-218 behavior tests for [AssistantResponseActionRow]:
 * - Sources chip is removed from the row even when web search sources exist.
 * - Overflow menu always shows Stats, and shows Sources only when sources exist.
 * - TTS playback states remain wired on the naked icon buttons.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class AssistantResponseActionRowTest {
    private val sampleSources =
        listOf(
            WebSearchSourceUi(
                title = "Example",
                url = "https://example.com",
                content = "Snippet",
                extracted = true,
            ),
        )

    private fun message(sources: List<WebSearchSourceUi>) =
        ChatMessage(
            id = "m-1",
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content = ContentUi(text = "answer"),
            formattedTimestamp = "1:00 PM",
            webSearchSources = sources,
        )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun sourcesMovedToOverflowMenuAndOnlyShownWhenPresent(): TestResult =
        runComposeUiTest {
            var currentSources by mutableStateOf(sampleSources)
            var sourcesClicks = 0
            var statsClicks = 0
            var shareClicks = 0

            setContent {
                EnclaveTheme {
                    AssistantResponseActionRow(
                        message = message(currentSources),
                        contentText = "answer",
                        isComplete = true,
                        ttsPlayback =
                            TtsPlaybackState(
                                hasTtsProviderAssigned = true,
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
                                onShareClick = { shareClicks++ },
                                onShowSources = { sourcesClicks++ },
                                onStatsClick = { statsClicks++ },
                                onOpenToolCallsSheet = {},
                            ),
                    )
                }
            }

            // Sources is absent from the row itself.
            onAllNodesWithText("Sources").assertCountEquals(0)
            onNodeWithContentDescription("Share").assertIsDisplayed().performClick()
            onNodeWithContentDescription("Copy response").assertIsDisplayed()
            onNodeWithContentDescription("Read aloud").assertIsDisplayed()
            onNodeWithText("1:00 PM").assertIsDisplayed()
            assertEquals(1, shareClicks)

            // With sources present, overflow menu exposes Stats and Sources.
            onNodeWithContentDescription("More response actions").performClick()
            onNodeWithText("Stats").assertIsDisplayed()
            onNodeWithText("Sources").assertIsDisplayed().performClick()
            assertEquals(1, sourcesClicks)

            // Menu dismisses after clicking Sources.
            onAllNodesWithText("Stats").assertCountEquals(0)

            // Without sources, overflow menu exposes only Stats.
            currentSources = emptyList()
            waitForIdle()
            onNodeWithContentDescription("More response actions").performClick()
            onAllNodesWithText("Sources").assertCountEquals(0)
            onNodeWithText("Stats").assertIsDisplayed().performClick()
            assertEquals(1, statsClicks)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun ttsStatesWorkInNakedActionRow(): TestResult =
        runComposeUiTest {
            var hasProvider by mutableStateOf(false)
            var isLoading by mutableStateOf(false)
            var isPlaying by mutableStateOf(false)
            var isPaused by mutableStateOf(false)
            var playedText: String? = null
            var pauseClicks = 0

            setContent {
                EnclaveTheme {
                    AssistantResponseActionRow(
                        message = message(emptyList()),
                        contentText = "spoken answer",
                        isComplete = true,
                        ttsPlayback =
                            TtsPlaybackState(
                                hasTtsProviderAssigned = hasProvider,
                                isPlayingTts = isPlaying,
                                isLoadingTts = isLoading,
                                isPausedTts = isPaused,
                            ),
                        callbacks =
                            AssistantResponseCallbacks(
                                onPlayAudio = { playedText = it },
                                onPauseAudio = { pauseClicks++ },
                                onArtifactCardClick = { _, _ -> },
                                onNavigateToStudio = { _, _, _, _ -> },
                                onShareClick = {},
                                onShowSources = {},
                                onOpenToolCallsSheet = {},
                            ),
                    )
                }
            }

            // No provider assigned -> no TTS button.
            onAllNodesWithContentDescription("Read aloud").assertCountEquals(0)
            onAllNodesWithContentDescription("Pause audio").assertCountEquals(0)
            onAllNodesWithContentDescription("Resume audio").assertCountEquals(0)

            // Idle -> Read aloud.
            hasProvider = true
            waitForIdle()
            onNodeWithContentDescription("Read aloud").performClick()
            assertEquals("spoken answer", playedText)

            // Playing -> Pause audio.
            isPlaying = true
            waitForIdle()
            onNodeWithContentDescription("Pause audio").performClick()
            assertEquals(1, pauseClicks)

            // Paused -> Resume audio.
            playedText = null
            isPlaying = false
            isPaused = true
            waitForIdle()
            onNodeWithContentDescription("Resume audio").performClick()
            assertEquals("spoken answer", playedText)

            // Loading -> action buttons replaced by progress indicator.
            isLoading = true
            waitForIdle()
            onAllNodesWithContentDescription("Read aloud").assertCountEquals(0)
            onAllNodesWithContentDescription("Pause audio").assertCountEquals(0)
            onAllNodesWithContentDescription("Resume audio").assertCountEquals(0)
        }
}
