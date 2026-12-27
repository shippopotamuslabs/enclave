package com.browntowndev.enclave.domain.model.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Tests for MessageState enum.
 */
class MessageStateTest {
    @Test
    fun messageState_hasExactlyFiveValues() {
        val values = MessageState.entries
        assertEquals(5, values.size)
    }

    @Test
    fun stageToMessageStateCoversEveryStage() {
        assertEquals(MessageState.ENGINE_LOADING, TurnStage.LOADING.toMessageState())
        assertEquals(MessageState.PROCESSING, TurnStage.PROCESSING.toMessageState())
        assertEquals(MessageState.THINKING, TurnStage.THINKING.toMessageState())
        assertEquals(MessageState.GENERATING, TurnStage.GENERATING.toMessageState())
    }

    @Test
    fun messageStateToTurnPhaseRoundTripsEveryState() {
        MessageState.entries.forEach { state ->
            assertEquals(state, state.toTurnPhase().toMessageState(), "state=$state")
        }
        assertEquals(
            TurnPhase.Terminal(TurnOutcome.Finished),
            MessageState.COMPLETE.toTurnPhase(),
        )
    }

    @Test
    fun resolvedTurnPhaseCompleteRowBeatsActiveStampButKeepsTerminalStamp() {
        assertEquals(
            TurnPhase.Terminal(TurnOutcome.Finished),
            resolvedTurnPhase(TurnPhase.Active(TurnStage.GENERATING), MessageState.COMPLETE),
        )
        val failed = TurnPhase.Terminal(TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal))
        assertEquals(failed, resolvedTurnPhase(failed, MessageState.COMPLETE))
        assertEquals(
            TurnPhase.Active(TurnStage.LOADING),
            resolvedTurnPhase(TurnPhase.Active(TurnStage.LOADING), MessageState.PROCESSING),
        )
        assertEquals(
            TurnPhase.Active(TurnStage.THINKING),
            resolvedTurnPhase(null, MessageState.THINKING),
        )
    }
}
