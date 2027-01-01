package com.browntowndev.enclave.feature.chat.components.assistantresponse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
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
import com.browntowndev.enclave.feature.chat.ContentUi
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

    private fun toolCard(callId: String) =
        ToolCallCardUi(
            callId = callId,
            toolName = "web_search",
            title = "web_search",
            iconToken = ToolIconUi.BUILD,
            tintToken = ToolTintUi.SLATE,
            status = ToolCallStatusUi.COMPLETED,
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
                    Box(modifier = Modifier.size(360.dp, 800.dp)) {
                        MessageList(
                            messages = listOf(user("user-i", "interleave question"), interleavedTurn),
                            hasActiveIndicator = false,
                            isPreview = true,
                        )
                    }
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
                    Box(modifier = Modifier.size(360.dp, 480.dp)) {
                        MessageList(
                            messages = messages,
                            hasActiveIndicator = false,
                            isPreview = true,
                        )
                    }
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
                    Box(modifier = Modifier.size(360.dp, 800.dp)) {
                        MessageList(
                            messages =
                                listOf(
                                    user("user-0", "first question"),
                                    tallAssistant("assistant-0", "earlier answer"),
                                    user("user-target", "target question"),
                                    targetTurn,
                                ),
                            hasActiveIndicator = false,
                            isPreview = true,
                        )
                    }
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
                    Box(modifier = Modifier.size(360.dp, 480.dp)) {
                        MessageList(
                            messages = messages,
                            hasActiveIndicator = false,
                            isPreview = true,
                        )
                    }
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
}
