package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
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
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ProvideDetailBottomSheet
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class AssistantResponseFinalSeatUiTest {
    private fun assistantMessage(
        text: String,
        pipelineStep: PipelineStepUi?,
        indicatorState: IndicatorState = IndicatorState.Complete(thinkingData = null),
    ) = ChatMessage(
        id = "msg-1",
        chatId = "chat-1",
        role = MessageRole.Assistant,
        content = ContentUi(text = text, pipelineStep = pipelineStep),
        formattedTimestamp = "10:00 AM",
        indicatorState = indicatorState,
        modelDisplayName = "Test Model",
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun completedFinalReviewCardOpensResultsSheetInsteadOfSeatPicker(): TestResult =
        runComposeUiTest {
            var clickedSeat: PipelineStepUi? = null
            setContent {
                EnclaveTheme {
                    ProvideDetailBottomSheet {
                        AssistantResponse(
                            message =
                                assistantMessage(
                                    text = "The final reviewed answer.",
                                    pipelineStep = PipelineStepUi.FINAL,
                                ),
                            onCouncilSeatClick = { seat -> clickedSeat = seat },
                        )
                    }
                }
            }

            onNodeWithText("Final Review Results").assertIsDisplayed()
            onNodeWithText("Final Review Results").performClick()
            waitUntil(timeoutMillis = 5_000) {
                onAllNodesWithText("Final Review Results").fetchSemanticsNodes().size == 2 &&
                    onAllNodesWithText("The final reviewed answer.").fetchSemanticsNodes().size == 2
            }
            assertNull(clickedSeat)
            onAllNodesWithText("Final Review Results").assertCountEquals(2)
            onAllNodesWithText("The final reviewed answer.").assertCountEquals(2)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun fastChatMessageShowsNoFinalReviewCard(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    AssistantResponse(
                        message =
                            assistantMessage(
                                text = "A normal fast response.",
                                pipelineStep = null,
                            ),
                        onCouncilSeatClick = {},
                    )
                }
            }

            waitUntil(timeoutMillis = 5_000) {
                onNodeWithText("A normal fast response.").isDisplayed()
            }
            onAllNodesWithText("Final Review Results").assertCountEquals(0)
            onNodeWithText("A normal fast response.").assertIsDisplayed()
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun inFlightFinalStepWithNoOutputShowsNoFinalReviewCard(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    AssistantResponse(
                        message =
                            assistantMessage(
                                text = "",
                                pipelineStep = PipelineStepUi.FINAL,
                                indicatorState = IndicatorState.Processing,
                            ),
                        onCouncilSeatClick = {},
                    )
                }
            }

            onAllNodesWithText("Final Review Results").assertCountEquals(0)
            assertEquals(
                0,
                onAllNodesWithText("Tap to View").fetchSemanticsNodes().size,
            )
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun streamingFinalStepWithPartialOutputShowsNoFinalReviewCard(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    AssistantResponse(
                        message =
                            assistantMessage(
                                text = "Partial streaming text",
                                pipelineStep = PipelineStepUi.FINAL,
                                indicatorState = IndicatorState.Generating(thinkingData = null),
                            ),
                        onCouncilSeatClick = {},
                    )
                }
            }

            onAllNodesWithText("Final Review Results").assertCountEquals(0)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun completedFinalStepWithBlankOutputShowsNoFinalReviewCard(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    AssistantResponse(
                        message =
                            assistantMessage(
                                text = "   ",
                                pipelineStep = PipelineStepUi.FINAL,
                                indicatorState = IndicatorState.Complete(thinkingData = null),
                            ),
                        onCouncilSeatClick = {},
                    )
                }
            }

            onAllNodesWithText("Final Review Results").assertCountEquals(0)
            onAllNodesWithText("Tap to View").assertCountEquals(0)
        }
}
