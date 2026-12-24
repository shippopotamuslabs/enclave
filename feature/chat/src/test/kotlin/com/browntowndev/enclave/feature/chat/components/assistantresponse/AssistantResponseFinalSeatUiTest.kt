package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-623 R1: the FINAL (Final Review) seat must be reachable from the
 * production message UI. With a seat callback present, the FINAL message
 * shows a tappable CompletedStepRow whose tap fires the seat callback;
 * without one (previews) no seat row renders and the final message is
 * unchanged.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class AssistantResponseFinalSeatUiTest {
    private fun finalMessage() =
        ChatMessage(
            id = "msg-final",
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content =
                ContentUi(
                    text = "The final reviewed answer.",
                    pipelineStep = PipelineStepUi.FINAL,
                ),
            formattedTimestamp = "10:00 AM",
            indicatorState = IndicatorState.Complete(thinkingData = null),
            modelDisplayName = "Test Model",
        )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun finalSeatRowTapInvokesCouncilSeatCallback(): TestResult =
        runComposeUiTest {
            var clickedSeat: PipelineStepUi? = null
            setContent {
                EnclaveTheme {
                    AssistantResponse(
                        message = finalMessage(),
                        onCouncilSeatClick = { seat -> clickedSeat = seat },
                    )
                }
            }

            onNodeWithText("Final Review Results").assertIsDisplayed()
            onNodeWithText("Final Review Results").performClick()
            assertEquals(PipelineStepUi.FINAL, clickedSeat)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun finalMessageWithoutSeatCallbackShowsNoSeatRow(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    AssistantResponse(
                        message = finalMessage(),
                        isPreview = true,
                    )
                }
            }

            onAllNodesWithText("Final Review Results").assertCountEquals(0)
            assertNotNull(onNodeWithText("The final reviewed answer.").fetchSemanticsNode())
        }
}
