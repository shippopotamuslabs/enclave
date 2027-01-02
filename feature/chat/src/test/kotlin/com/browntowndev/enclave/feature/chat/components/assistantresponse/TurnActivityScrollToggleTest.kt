package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModelConfigurationUi
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.ToolIconUi
import com.browntowndev.enclave.feature.chat.ToolTintUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.components.messagelist.MessageList
import kotlinx.coroutines.test.TestResult
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.math.abs

/**
 * Scroll-toggle probe: expanding the activity collapsible that sits between
 * the above-marker and below-marker answers must not move the above-marker
 * on screen, while the below-marker moves down by the tree height. Public
 * path only: real [MessageList], public scroll APIs, no test hooks.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
class TurnActivityScrollToggleTest {

    private fun user(id: String, text: String) =
        ChatMessage(
            id = id,
            chatId = "chat-1",
            role = MessageRole.User,
            content = ContentUi(text = text),
            formattedTimestamp = "10:00 AM",
        )

    private fun assistant(id: String, text: String) =
        ChatMessage(
            id = id,
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content = ContentUi(text = text),
            formattedTimestamp = "10:01 AM",
        )

    private fun tallAssistant(id: String, marker: String) =
        ChatMessage(
            id = id,
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content = ContentUi(text = ""),
            formattedTimestamp = "10:01 AM",
            transcriptSegments =
                listOf(
                    TranscriptSegmentUi.AnswerBlock(
                        ordinal = 0,
                        text = marker + "\n\n" + "filler line of following content\n\n".repeat(18),
                    ),
                ),
        )

    private fun toolCard(
        callId: String,
        status: ToolCallStatusUi = ToolCallStatusUi.COMPLETED,
    ) =
        ToolCallCardUi(
            callId = callId,
            toolName = "web_search",
            title = "web_search",
            iconToken = ToolIconUi.BUILD,
            tintToken = ToolTintUi.SLATE,
            status = status,
            summary = "web_search",
        )

    private val targetTurn =
        ChatMessage(
            id = "assistant-target",
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content = ContentUi(text = ""),
            formattedTimestamp = "10:02 AM",
            transcriptSegments =
                listOf(
                    TranscriptSegmentUi.ThinkingBlock(
                        ordinal = 0,
                        text = "thinking before the above marker",
                        durationSeconds = 10L,
                    ),
                    TranscriptSegmentUi.AnswerBlock(ordinal = 1, text = "above-marker"),
                    TranscriptSegmentUi.ToolCallsRow(
                        ordinal = 2,
                        label = "wave",
                        isRunning = false,
                        calls = listOf(toolCard("a"), toolCard("b")),
                        failedCount = 0,
                    ),
                    TranscriptSegmentUi.AnswerBlock(ordinal = 3, text = "below-marker"),
                ),
        )

    private val messages =
        listOf(
            user("user-0", "first question"),
            tallAssistant("assistant-0", "earlier answer"),
            user("user-target", "target question"),
            targetTurn,
            tallAssistant("assistant-after-1", "following one"),
            tallAssistant("assistant-after-2", "following two"),
        )

    @Composable
    private fun TurnActivityMessageListContent(
        messages: List<ChatMessage>,
        heightDp: Int,
    ) {
        Box(modifier = Modifier.size(360.dp, heightDp.dp)) {
            MessageList(
                messages = messages,
                hasActiveIndicator = false,
                chatModelConfiguration = ChatModelConfigurationUi.CONFIGURED,
                isPreview = true,
            )
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun interleavedTurnRendersEachRunCollapsibleInPlace(): TestResult =
        runComposeUiTest {
            val interleavedTurn =
                ChatMessage(
                    id = "assistant-interleaved",
                    chatId = "chat-1",
                    role = MessageRole.Assistant,
                    content = ContentUi(text = ""),
                    formattedTimestamp = "10:03 AM",
                    transcriptSegments =
                        listOf(
                            TranscriptSegmentUi.ThinkingBlock(
                                ordinal = 0,
                                text = "thinking before a1",
                                durationSeconds = 10L,
                            ),
                            TranscriptSegmentUi.AnswerBlock(ordinal = 1, text = "interleave-a1"),
                            TranscriptSegmentUi.ToolCallsRow(
                                ordinal = 2,
                                label = "wave",
                                isRunning = false,
                                calls = listOf(toolCard("a"), toolCard("b")),
                                failedCount = 0,
                            ),
                            TranscriptSegmentUi.AnswerBlock(ordinal = 3, text = "interleave-a2"),
                        ),
                )
            setContent {
                EnclaveTheme {
                    TurnActivityMessageListContent(
                        messages = listOf(user("user-i", "interleave question"), interleavedTurn),
                        heightDp = 800,
                    )
                }
            }

            fun topOf(text: String): Float = onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

            val header1 = topOf("Thought 10s")
            val a1 = topOf("interleave-a1")
            val header2 = topOf("Called 2 tools")
            val a2 = topOf("interleave-a2")
            println("SCROLLTEST interleave order: header1=$header1 a1=$a1 header2=$header2 a2=$a2")
            assertTrue(header1 < a1, "first header ($header1) must sit above a1 ($a1)")
            assertTrue(a1 < header2, "a1 ($a1) must sit above second header ($header2)")
            assertTrue(header2 < a2, "second header ($header2) must sit above a2 ($a2)")
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun togglingActivityBetweenMarkersKeepsAboveMarkerFixed(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    TurnActivityMessageListContent(messages = messages, heightDp = 480)
                }
            }

            // Public-path positioning only: scroll the above-marker into view.
            onNodeWithText("above-marker").assertExists()
            onNode(hasScrollAction()).performScrollToNode(hasText("above-marker"))
            onNodeWithText("above-marker").assertIsDisplayed()
            // The tools header sits between the markers: after the interleave
            // fix it reads "Called 2 tools"; on the original aggregated turn it
            // is the single "Thought 10s, Called 2 tools" header (substring hit).
            // onFirst: when expanded, the tools sub-row carries the same words.
            onAllNodesWithText("Called 2 tools", substring = true).onFirst().assertIsDisplayed()

            fun topOf(text: String): Float = onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

            val aboveBefore = topOf("above-marker")
            val belowBefore = topOf("below-marker")
            println("SCROLLTEST before expand: above=$aboveBefore below=$belowBefore")

            mainClock.autoAdvance = false
            onAllNodesWithText("Called 2 tools", substring = true).onFirst().performClick()
            mainClock.advanceTimeBy(500L)
            mainClock.autoAdvance = true
            waitForIdle()

            val aboveExpanded = topOf("above-marker")
            val belowExpanded = topOf("below-marker")
            println("SCROLLTEST after expand: above=$aboveExpanded below=$belowExpanded")
            println(
                "SCROLLTEST expand delta: above=${aboveExpanded - aboveBefore} below=${belowExpanded - belowBefore}",
            )

            // Tolerance 1px: the above-marker must not jump when the tree grows below it.
            assertTrue(
                abs(aboveExpanded - aboveBefore) <= 1f,
                "above-marker jumped by ${aboveExpanded - aboveBefore}px on expand",
            )
            assertTrue(
                belowExpanded > belowBefore,
                "below-marker did not move down on expand (delta=${belowExpanded - belowBefore})",
            )

            mainClock.autoAdvance = false
            onAllNodesWithText("Called 2 tools", substring = true).onFirst().performClick()
            mainClock.advanceTimeBy(500L)
            mainClock.autoAdvance = true
            waitForIdle()

            val aboveCollapsed = topOf("above-marker")
            val belowCollapsed = topOf("below-marker")
            println("SCROLLTEST after collapse: above=$aboveCollapsed below=$belowCollapsed")
            println(
                "SCROLLTEST collapse delta: above=${aboveCollapsed - aboveBefore} below=${belowCollapsed - belowBefore}",
            )
            assertTrue(
                abs(aboveCollapsed - aboveBefore) <= 1f,
                "above-marker jumped by ${aboveCollapsed - aboveBefore}px on collapse",
            )
            assertTrue(
                belowCollapsed < belowExpanded,
                "below-marker did not move up on collapse (delta=${belowCollapsed - belowExpanded})",
            )
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun togglingActivityAtBottomKeepsAboveMarkerFixed(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    TurnActivityMessageListContent(
                        messages =
                            listOf(
                                user("user-0", "first question"),
                                tallAssistant("assistant-0", "earlier answer"),
                                user("user-target", "target question"),
                                targetTurn,
                            ),
                        heightDp = 800,
                    )
                }
            }

            // Target turn is the last message, so the bottom spacer rides in
            // its item. Scroll the below-marker (bottom of the last turn) in.
            onNodeWithText("below-marker").assertExists()
            onNode(hasScrollAction()).performScrollToNode(hasText("below-marker"))
            onNodeWithText("below-marker").assertIsDisplayed()
            // Scroll back a touch from the very bottom: pinned at maximum
            // scroll, the lazy list clamps its offset when the spacer
            // resizes the last item on toggle, which would move every
            // marker on screen even though the item itself does not move.
            onNode(hasScrollAction()).performTouchInput { swipeDown(startY = center.y - 25f, endY = center.y + 25f) }
            onAllNodesWithText("Called 2 tools", substring = true).onFirst().assertIsDisplayed()

            fun topOf(text: String): Float = onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

            val aboveBefore = topOf("above-marker")
            val belowBefore = topOf("below-marker")
            println("SCROLLTEST at-bottom before expand: above=$aboveBefore below=$belowBefore")

            mainClock.autoAdvance = false
            onAllNodesWithText("Called 2 tools", substring = true).onFirst().performClick()
            mainClock.advanceTimeBy(500L)
            mainClock.autoAdvance = true
            waitForIdle()

            val aboveExpanded = topOf("above-marker")
            val belowExpanded = topOf("below-marker")
            println("SCROLLTEST at-bottom after expand: above=$aboveExpanded below=$belowExpanded")

            mainClock.autoAdvance = false
            onAllNodesWithText("Called 2 tools", substring = true).onFirst().performClick()
            mainClock.advanceTimeBy(500L)
            mainClock.autoAdvance = true
            waitForIdle()

            val aboveCollapsed = topOf("above-marker")
            val belowCollapsed = topOf("below-marker")
            println("SCROLLTEST at-bottom after collapse: above=$aboveCollapsed below=$belowCollapsed")
            assertTrue(
                abs(aboveExpanded - aboveBefore) <= 1f,
                "above-marker jumped by ${aboveExpanded - aboveBefore}px on expand at bottom",
            )
            assertTrue(
                belowExpanded > belowBefore,
                "below-marker did not move down on expand at bottom (delta=${belowExpanded - belowBefore})",
            )
            assertTrue(
                abs(aboveCollapsed - aboveBefore) <= 1f,
                "above-marker jumped by ${aboveCollapsed - aboveBefore}px on collapse at bottom",
            )
            assertTrue(
                belowCollapsed < belowExpanded,
                "below-marker did not move up on collapse at bottom (delta=${belowCollapsed - belowExpanded})",
            )
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun togglingActivityMidAnimationShowsIntermediateOffset(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    TurnActivityMessageListContent(messages = messages, heightDp = 480)
                }
            }

            onNodeWithText("above-marker").assertExists()
            onNode(hasScrollAction()).performScrollToNode(hasText("above-marker"))
            onNodeWithText("above-marker").assertIsDisplayed()

            fun topOf(text: String): Float = onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top

            val belowBefore = topOf("below-marker")
            println("SCROLLTEST mid-anim before expand: below=$belowBefore")

            mainClock.autoAdvance = false
            onAllNodesWithText("Called 2 tools", substring = true).onFirst().performClick()
            // Half-way through the 200ms expand: the tree is partly grown.
            mainClock.advanceTimeBy(100L)
            val belowMid = topOf("below-marker")
            val midDelta = belowMid - belowBefore
            println("SCROLLTEST mid-anim at 100ms: below=$belowMid midDelta=$midDelta")

            // Run the clock past the end of the animation (500ms total).
            mainClock.advanceTimeBy(400L)
            mainClock.autoAdvance = true
            waitForIdle()

            val belowExpanded = topOf("below-marker")
            val fullDelta = belowExpanded - belowBefore
            println("SCROLLTEST mid-anim after expand: below=$belowExpanded fullDelta=$fullDelta")

            assertTrue(
                midDelta > 0f,
                "below-marker had not started moving at 100ms (midDelta=$midDelta, fullDelta=$fullDelta)",
            )
            assertTrue(
                midDelta < fullDelta,
                "below-marker had finished moving at 100ms (midDelta=$midDelta, fullDelta=$fullDelta)",
            )
        }

    // ENC-1463: live is per run, not per message. A streaming turn must not
    // mark finished runs live ("Thinking" header, expanded) just because the
    // message-level isStreaming flag is true.
    private fun twoRunMessage(
        id: String,
        secondRunStreaming: Boolean,
    ) = ChatMessage(
        id = id,
        chatId = "chat-1",
        role = MessageRole.Assistant,
        content = ContentUi(text = ""),
        formattedTimestamp = "10:04 AM",
        transcriptSegments =
            listOf(
                TranscriptSegmentUi.ThinkingBlock(
                    ordinal = 0,
                    text = "finished first thought",
                    durationSeconds = 10L,
                ),
                TranscriptSegmentUi.AnswerBlock(ordinal = 1, text = "mid-answer"),
                TranscriptSegmentUi.ThinkingBlock(
                    ordinal = 2,
                    text = "second thought",
                    durationSeconds = if (secondRunStreaming) null else 5L,
                    thinkingStartTimeMs = if (secondRunStreaming) 1L else null,
                    isStreaming = secondRunStreaming,
                ),
                TranscriptSegmentUi.AnswerBlock(ordinal = 3, text = "tail-answer"),
            ),
    )

    @Composable
    private fun TranscriptUnderTest(message: ChatMessage) {
        Box(modifier = Modifier.size(360.dp, 800.dp)) {
            Column {
                AssistantResponseTranscript(
                    message = message,
                    contentText = "",
                    isStreaming = true,
                    isPreview = true,
                    trailingStatusIndicator = null,
                    onOpenToolCallsSheet = {},
                    onOpenThinkingSheet = { _, _, _, _ -> },
                )
            }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun streamingTurnMarksOnlyRunningRunLive(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    TranscriptUnderTest(twoRunMessage(id = "assistant-two-run-live", secondRunStreaming = true))
                }
            }

            // Finished run: summary header, collapsed (no sub-row).
            onAllNodesWithText("Thought 10s").assertCountEquals(1)
            onAllNodesWithText("Thought for 10s").assertCountEquals(0)
            // Active run: exactly one bare "Thinking" header, collapsed by
            // default (ENC-1481: every run starts collapsed). With
            // isPreview=true the streaming elapsed stays at zero seconds,
            // so the header reads bare (ENC-1484: never "Thinking 0s") and
            // the streaming sub-row stays absent until the user taps.
            onAllNodesWithText("Thinking").assertCountEquals(1)
            onAllNodesWithText("Thinking 0s").assertCountEquals(0)
            onAllNodesWithText("Thought for 0s", substring = true).assertCountEquals(0)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun streamingTurnWithAllRunsFinishedShowsNoLiveRun(): TestResult =
        runComposeUiTest {
            setContent {
                EnclaveTheme {
                    TranscriptUnderTest(twoRunMessage(id = "assistant-two-run-finished", secondRunStreaming = false))
                }
            }

            onAllNodesWithText("Thinking", substring = true).assertCountEquals(0)
            onAllNodesWithText("Thought 10s").assertCountEquals(1)
            onAllNodesWithText("Thought 5s").assertCountEquals(1)
            onAllNodesWithText("Thought for 10s").assertCountEquals(0)
            onAllNodesWithText("Thought for 5s").assertCountEquals(0)
        }

    // ENC-1463: while a tool wave runs, the live header names the wave
    // ("Calling 2 tools") instead of the static "Thinking" (ENC-1481: the
    // run starts collapsed, so neither sub-row shows until a tap).
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun runningToolWaveShowsCallingHeaderCollapsedByDefault(): TestResult =
        runComposeUiTest {
            val runningWaveTurn =
                ChatMessage(
                    id = "assistant-running-wave",
                    chatId = "chat-1",
                    role = MessageRole.Assistant,
                    content = ContentUi(text = ""),
                    formattedTimestamp = "10:05 AM",
                    transcriptSegments =
                        listOf(
                            TranscriptSegmentUi.ThinkingBlock(
                                ordinal = 0,
                                text = "finished thought before the wave",
                                durationSeconds = 10L,
                            ),
                            TranscriptSegmentUi.ToolCallsRow(
                                ordinal = 1,
                                label = "wave",
                                isRunning = true,
                                calls =
                                    listOf(
                                        toolCard("a", status = ToolCallStatusUi.RUNNING),
                                        toolCard("b", status = ToolCallStatusUi.RUNNING),
                                    ),
                                failedCount = 0,
                            ),
                        ),
                )
            setContent {
                EnclaveTheme {
                    TranscriptUnderTest(runningWaveTurn)
                }
            }

            onAllNodesWithText("Calling 2 tools").assertCountEquals(1)
            onAllNodesWithText("Thinking", substring = true).assertCountEquals(0)
            // Collapsed by default: neither sub-row renders.
            onAllNodesWithText("Thought for 10s", substring = true).assertCountEquals(0)
            onAllNodesWithText("Called 2 tools", substring = true).assertCountEquals(0)
        }

    // ENC-1481: expanded state changes only on a user tap. A live run
    // starts collapsed; tapping expands it, and the run finishing (same
    // message id and anchor ordinal, live flips off) must not reset it.
    private fun singleThoughtMessage(
        id: String,
        streaming: Boolean,
        durationSeconds: Long?,
    ) = ChatMessage(
        id = id,
        chatId = "chat-1",
        role = MessageRole.Assistant,
        content = ContentUi(text = ""),
        formattedTimestamp = "10:06 AM",
        transcriptSegments =
            listOf(
                TranscriptSegmentUi.ThinkingBlock(
                    ordinal = 0,
                    text = "only thought",
                    durationSeconds = durationSeconds,
                    thinkingStartTimeMs = if (streaming) 1L else null,
                    isStreaming = streaming,
                ),
            ),
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun tapExpandedLiveRunStaysExpandedWhenRunFinishes(): TestResult =
        runComposeUiTest {
            var current by
                mutableStateOf(
                    singleThoughtMessage(
                        id = "assistant-live-then-finished",
                        streaming = true,
                        durationSeconds = null,
                    ),
                )
            setContent {
                EnclaveTheme {
                    TranscriptUnderTest(current)
                }
            }

            // Live run starts collapsed: header only, no sub-row. Preview
            // pauses the ticker at zero, so the header reads bare
            // "Thinking" (ENC-1484: never "Thinking 0s").
            onAllNodesWithText("Thinking").assertCountEquals(1)
            onAllNodesWithText("Thinking 0s").assertCountEquals(0)
            onAllNodesWithText("Thought for 0s", substring = true).assertCountEquals(0)

            onNodeWithText("Thinking").performClick()
            waitForIdle()
            // ENC-1484 Bug 1: the expanded streaming sub-row uses live
            // grammar ("Thinking" at zero preview elapsed), never the
            // finished "Thought for" lead.
            onAllNodesWithText("Thinking").assertCountEquals(2)
            onAllNodesWithText("Thought for", substring = true).assertCountEquals(0)

            // The run finishes under the same anchor: the header becomes
            // the summary header and the tap-expanded state survives.
            current =
                singleThoughtMessage(
                    id = "assistant-live-then-finished",
                    streaming = false,
                    durationSeconds = 5L,
                )
            waitForIdle()

            onAllNodesWithText("Thinking", substring = true).assertCountEquals(0)
            onAllNodesWithText("Thought 5s").assertCountEquals(1)
            onAllNodesWithText("Thought for 5s", substring = true).assertCountEquals(1)
        }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun finishedRunStaysCollapsedWhenSegmentsChange(): TestResult =
        runComposeUiTest {
            var current by
                mutableStateOf(
                    singleThoughtMessage(
                        id = "assistant-finished-stays-collapsed",
                        streaming = false,
                        durationSeconds = 5L,
                    ),
                )
            setContent {
                EnclaveTheme {
                    TranscriptUnderTest(current)
                }
            }

            onAllNodesWithText("Thought 5s").assertCountEquals(1)
            onAllNodesWithText("Thought for 5s", substring = true).assertCountEquals(0)

            // Same id and anchor, new duration: the header proves the
            // recomposition landed, and the run stays collapsed.
            current =
                singleThoughtMessage(
                    id = "assistant-finished-stays-collapsed",
                    streaming = false,
                    durationSeconds = 6L,
                )
            waitForIdle()

            onAllNodesWithText("Thought 6s").assertCountEquals(1)
            onAllNodesWithText("Thought for 6s", substring = true).assertCountEquals(0)
        }

    // ENC-1483 device cell: finished Think+wave run, phase Thinking, no
    // streaming segment yet (chunkless reasoning gap). Exactly one live
    // row must show: the phase-live header. The finished summary header
    // and the trailing strip both stay absent. Public MessageList path.
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun chunklessGapShowsSinglePhaseLiveHeader(): TestResult =
        runComposeUiTest {
            val gapTurn =
                ChatMessage(
                    id = "assistant-chunkless-gap",
                    chatId = "chat-1",
                    role = MessageRole.Assistant,
                    content = ContentUi(text = ""),
                    formattedTimestamp = "10:06 AM",
                    indicatorState =
                        IndicatorState.Thinking(
                            thinkingRaw = "first thought",
                            thinkingDurationSeconds = 2L,
                            thinkingStartTime = 1L,
                        ),
                    transcriptSegments =
                        listOf(
                            TranscriptSegmentUi.ThinkingBlock(
                                ordinal = 0,
                                text = "first thought done",
                                durationSeconds = 2L,
                            ),
                            TranscriptSegmentUi.ToolCallsRow(
                                ordinal = 1,
                                label = "wave",
                                isRunning = false,
                                calls = listOf(toolCard("a"), toolCard("b")),
                                failedCount = 0,
                            ),
                        ),
                )
            setContent {
                EnclaveTheme {
                    TurnActivityMessageListContent(
                        messages = listOf(user("user-gap", "gap question"), gapTurn),
                        heightDp = 800,
                    )
                }
            }

            // isPreview pauses the ticker: the live header reads the bare
            // label, as a streaming header does at zero seconds.
            onAllNodesWithText("Thinking").assertCountEquals(1)
            onAllNodesWithText("Thought 2s", substring = true).assertCountEquals(0)
            onAllNodesWithText("Thinking...", substring = true).assertCountEquals(0)
        }
}
