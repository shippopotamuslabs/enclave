package com.browntowndev.enclave.domain.model.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests for MessageState enum.
 */
class MessageStateTest {
    @Test
    fun messageState_hasExactlySevenValuesSliceGAddsFailedAndCancelled() {
        val values = MessageState.entries
        assertEquals(7, values.size)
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

    @Test
    fun durableTerminalStatesAreTerminalTransientStatesAreNot() {
        assertTrue(MessageState.COMPLETE.isTerminal)
        assertTrue(MessageState.FAILED.isTerminal)
        assertTrue(MessageState.CANCELLED.isTerminal)
        assertFalse(MessageState.PROCESSING.isTerminal)
        assertFalse(MessageState.THINKING.isTerminal)
        assertFalse(MessageState.GENERATING.isTerminal)
        assertFalse(MessageState.ENGINE_LOADING.isTerminal)
    }

    @Test
    fun fromApiValueParsesFailedAndCancelled() {
        assertEquals(MessageState.FAILED, MessageState.fromApiValue("failed"))
        assertEquals(MessageState.FAILED, MessageState.fromApiValue("FAILED"))
        assertEquals(MessageState.CANCELLED, MessageState.fromApiValue("cancelled"))
        assertEquals(MessageState.CANCELLED, MessageState.fromApiValue("CANCELLED"))
    }

    @Test
    fun fromApiValueUnknownReadsAsProcessingNeverComplete() {
        assertEquals(MessageState.PROCESSING, MessageState.fromApiValue("future_state"))
        assertFalse(MessageState.isKnownApiValue("future_state"))
        assertTrue(MessageState.isKnownApiValue("failed"))
    }

    @Test
    fun outcomePersistedMappingCoversEveryTerminalOutcome() {
        assertEquals(MessageState.COMPLETE, TurnOutcome.Finished.persistedMessageState())
        assertEquals(
            MessageState.FAILED,
            TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal).persistedMessageState(),
        )
        assertEquals(
            "BUSY",
            TurnOutcome.Failed(TurnFailureKind.Classified(ChatInferenceFailureKind.BUSY)).persistedFailureKindCode(),
        )
        assertEquals(
            "TRANSPORT_FAILURE",
            TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal).persistedFailureKindCode(),
        )
        assertEquals(MessageState.CANCELLED, TurnOutcome.Cancelled.persistedMessageState())
        assertEquals(null, TurnOutcome.Cancelled.persistedFailureKindCode())
        assertEquals(MessageState.FAILED, TurnOutcome.Interrupted.persistedMessageState())
        assertEquals("TRANSPORT_FAILURE", TurnOutcome.Interrupted.persistedFailureKindCode())
        assertEquals(MessageState.PROCESSING, TurnOutcome.NotSaved.persistedMessageState())
        assertEquals(null, TurnOutcome.Finished.persistedFailureKindCode())
    }

    @Test
    fun failedRowReadsBackAsFailedTerminalWithKind() {
        assertEquals(
            TurnPhase.Terminal(TurnOutcome.Failed(TurnFailureKind.Classified(ChatInferenceFailureKind.BUSY))),
            MessageState.FAILED.toTurnPhase("BUSY"),
        )
        assertEquals(
            TurnPhase.Terminal(TurnOutcome.Cancelled),
            MessageState.CANCELLED.toTurnPhase(),
        )
        assertEquals(
            TurnPhase.Terminal(TurnOutcome.Failed(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN))),
            MessageState.FAILED.toTurnPhase(null),
        )
    }
