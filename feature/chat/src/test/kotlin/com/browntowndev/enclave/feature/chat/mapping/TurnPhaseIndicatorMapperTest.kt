package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.feature.chat.IndicatorState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TurnPhaseIndicatorMapperTest {
    @Test
    fun `screen activity E22 engine loading is generating but cannot stop`() {
        val loading = TurnPhaseIndicatorMapper.screenActivityFor(TurnPhase.Active(TurnStage.LOADING))

        assertTrue(loading.isGenerating)
        assertFalse(loading.canStop)
    }

    @Test
    fun `screen activity active past loading can stop`() {
        TurnStage.entries
            .filter { stage -> stage != TurnStage.LOADING }
            .forEach { stage ->
                val activity = TurnPhaseIndicatorMapper.screenActivityFor(TurnPhase.Active(stage))
                assertTrue(activity.isGenerating, "stage=$stage")
                assertTrue(activity.canStop, "stage=$stage")
            }
    }

    @Test
    fun `screen activity every terminal outcome is idle`() {
        val outcomes =
            listOf(
                TurnOutcome.Finished,
                TurnOutcome.Failed(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN)),
                TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal),
                TurnOutcome.Cancelled,
                TurnOutcome.Interrupted,
                TurnOutcome.NotSaved,
            )
        outcomes.forEach { outcome ->
            val activity = TurnPhaseIndicatorMapper.screenActivityFor(TurnPhase.Terminal(outcome))
            assertFalse(activity.isGenerating, "outcome=$outcome")
        }
        val idle = TurnPhaseIndicatorMapper.screenActivityFor(null)
        assertFalse(idle.isGenerating)
        assertTrue(idle.canStop)
    }

    @Test
    fun `indicator per active stage`() {
        assertEquals(
            IndicatorState.EngineLoading,
            TurnPhaseIndicatorMapper.indicatorStateFor(TurnPhase.Active(TurnStage.LOADING), assistantMessage()),
        )
        assertEquals(
            IndicatorState.Processing,
            TurnPhaseIndicatorMapper.indicatorStateFor(TurnPhase.Active(TurnStage.PROCESSING), assistantMessage()),
        )
        val thinking =
            TurnPhaseIndicatorMapper.indicatorStateFor(
                TurnPhase.Active(TurnStage.THINKING),
                assistantMessage(thinkingRaw = "planning"),
            )
        assertTrue(thinking is IndicatorState.Thinking)
        assertEquals("planning", (thinking as IndicatorState.Thinking).thinkingRaw)

        val generating =
            TurnPhaseIndicatorMapper.indicatorStateFor(
                TurnPhase.Active(TurnStage.GENERATING),
                assistantMessage(content = "partial answer"),
            )
        assertTrue(generating is IndicatorState.Generating)
    }

    @Test
    fun `indicator refinements processing with open thinking and generating awaiting first token`() {
        val openThinking =
            assistantMessage(
                state = MessageState.PROCESSING,
                transcriptSegments =
                    listOf(
                        MessageTranscriptSegment.Thinking(
                            ordinal = 0,
                            text = "planning",
                            thinkingStartTime = 1L,
                            thinkingEndTime = null,
                        ),
                    ),
            )
        assertTrue(
            TurnPhaseIndicatorMapper.indicatorStateFor(TurnPhase.Active(TurnStage.PROCESSING), openThinking)
                is IndicatorState.Thinking,
        )
        assertEquals(
            IndicatorState.Processing,
            TurnPhaseIndicatorMapper.indicatorStateFor(TurnPhase.Active(TurnStage.GENERATING), assistantMessage()),
        )
    }

    @Test
    fun `indicator every terminal outcome is complete`() {
        val outcomes =
            listOf(
                TurnOutcome.Finished,
                TurnOutcome.Failed(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN)),
                TurnOutcome.Cancelled,
                TurnOutcome.Interrupted,
                TurnOutcome.NotSaved,
            )
        outcomes.forEach { outcome ->
            val indicator =
                TurnPhaseIndicatorMapper.indicatorStateFor(
                    TurnPhase.Terminal(outcome),
                    assistantMessage(content = "done"),
                )
            assertTrue(indicator is IndicatorState.Complete, "outcome=$outcome")
        }
    }

    @Test
    fun `indicator falls back to persisted state when phase is unstamped`() {
        assertEquals(
            IndicatorState.Complete(thinkingData = null),
            TurnPhaseIndicatorMapper.indicatorStateFor(null, assistantMessage(state = MessageState.COMPLETE)),
        )
        assertEquals(
            IndicatorState.Processing,
            TurnPhaseIndicatorMapper.indicatorStateFor(null, assistantMessage(state = MessageState.PROCESSING)),
        )
        assertEquals(
            IndicatorState.EngineLoading,
            TurnPhaseIndicatorMapper.indicatorStateFor(null, assistantMessage(state = MessageState.ENGINE_LOADING)),
        )
        val generating =
            TurnPhaseIndicatorMapper.indicatorStateFor(
                null,
                assistantMessage(state = MessageState.GENERATING, content = "streaming"),
            )
        assertTrue(generating is IndicatorState.Generating)
    }

    @Test
    fun `indicator stamped phase wins over persisted state`() {
        val indicator =
            TurnPhaseIndicatorMapper.indicatorStateFor(
                TurnPhase.Active(TurnStage.LOADING),
                assistantMessage(state = MessageState.PROCESSING),
            )
        assertEquals(IndicatorState.EngineLoading, indicator)
    }

    @Test
    fun `complete row with active stamp resolves terminal and shows complete`() {
        val complete = assistantMessage(state = MessageState.COMPLETE, content = "done")
        val stamp = TurnPhase.Active(TurnStage.GENERATING)

        assertEquals(
            TurnPhase.Terminal(TurnOutcome.Finished),
            TurnPhaseIndicatorMapper.effectivePhase(stamp, complete),
        )
        assertEquals(
            IndicatorState.Complete(thinkingData = null),
            TurnPhaseIndicatorMapper.indicatorStateFor(stamp, complete),
        )
    }

    @Test
    fun `user message never shows an indicator`() {
        val user = assistantMessage().copy(role = Role.USER)
        assertEquals(
            IndicatorState.None,
            TurnPhaseIndicatorMapper.indicatorStateFor(TurnPhase.Active(TurnStage.GENERATING), user),
        )
    }

    private fun assistantMessage(
        state: MessageState = MessageState.PROCESSING,
        content: String = "",
        thinkingRaw: String? = null,
        transcriptSegments: List<MessageTranscriptSegment> = emptyList(),
    ): Message =
        Message(
            id = MessageId("a1"),
            chatId = ChatId("chat-1"),
            role = Role.ASSISTANT,
            content = Content(text = content),
            messageState = state,
            thinkingRaw = thinkingRaw,
            transcriptSegments = transcriptSegments,
        )
}
