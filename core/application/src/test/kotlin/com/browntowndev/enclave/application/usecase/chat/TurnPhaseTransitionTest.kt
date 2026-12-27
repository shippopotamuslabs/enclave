package com.browntowndev.enclave.application.usecase.chat

import java.util.stream.Stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind

class TurnPhaseTransitionTest {
    @Test
    fun `stage set is closed at exactly four values in progression order`() {
        assertEquals(
            listOf(
                TurnStage.LOADING,
                TurnStage.PROCESSING,
                TurnStage.THINKING,
                TurnStage.GENERATING,
            ),
            TurnStage.entries,
        )
    }

    @Test
    fun `terminal flag is true only for terminal phases`() {
        TurnStage.entries.forEach { stage ->
            assertFalse(TurnPhase.Active(stage).isTerminal)
        }
        terminalOutcomes().forEach { outcome ->
            assertTrue(TurnPhase.Terminal(outcome).isTerminal)
        }
    }

    @ParameterizedTest(name = "advance {0} -> {1} applies")
    @MethodSource("forwardOrSameStageMoves")
    fun `advance to same or later stage applies`(
        from: TurnStage,
        to: TurnStage,
    ) {
        val result =
            TurnPhaseTransitions.transition(
                phase = TurnPhase.Active(from),
                event = TurnPhaseEvent.AdvanceTo(to),
            )

        assertEquals(TurnPhaseTransition.Applied(TurnPhase.Active(to)), result)
    }

    @ParameterizedTest(name = "advance {0} -> {1} drops as regression")
    @MethodSource("stageRegressions")
    fun `advance to earlier stage drops and keeps phase`(
        from: TurnStage,
        to: TurnStage,
    ) {
        val phase = TurnPhase.Active(from)
        val event = TurnPhaseEvent.AdvanceTo(to)

        val result = TurnPhaseTransitions.transition(phase = phase, event = event)

        assertEquals(
            TurnPhaseTransition.Dropped(
                phase = phase,
                event = event,
                reason = TurnPhaseDropReason.STAGE_REGRESSION,
            ),
            result,
        )
    }

    @ParameterizedTest(name = "from {0} event {1} settles {2}")
    @MethodSource("terminalSettlements")
    fun `every terminal event settles every active stage`(
        stage: TurnStage,
        event: TurnPhaseEvent,
        outcome: TurnOutcome,
    ) {
        val result =
            TurnPhaseTransitions.transition(
                phase = TurnPhase.Active(stage),
                event = event,
            )

        assertEquals(TurnPhaseTransition.Applied(TurnPhase.Terminal(outcome)), result)
    }

    @ParameterizedTest(name = "terminal {0} absorbs event {1}")
    @MethodSource("terminalAbsorptions")
    fun `terminal phase absorbs every event kind for every outcome`(
        outcome: TurnOutcome,
        event: TurnPhaseEvent,
    ) {
        val phase = TurnPhase.Terminal(outcome)

        val result = TurnPhaseTransitions.transition(phase = phase, event = event)

        assertEquals(
            TurnPhaseTransition.Dropped(
                phase = phase,
                event = event,
                reason = TurnPhaseDropReason.TERMINAL_PHASE,
            ),
            result,
        )
    }

    @ParameterizedTest(name = "classifier kind {0} carries into failed outcome")
    @MethodSource("classifierKinds")
    fun `every classifier kind is representable as a classified failure`(
        kind: ChatInferenceFailureKind,
    ) {
        val result =
            TurnPhaseTransitions.transition(
                phase = TurnPhase.Active(TurnStage.PROCESSING),
                event = TurnPhaseEvent.Fail(TurnFailureKind.Classified(kind)),
            )

        assertEquals(
            TurnPhaseTransition.Applied(
                TurnPhase.Terminal(
                    TurnOutcome.Failed(
                        failureKind = TurnFailureKind.Classified(kind),
                        correlationId = null,
                    ),
                ),
            ),
            result,
        )
    }

    @Test
    fun `stream ended without terminal settles as failed with that kind`() {
        val result =
            TurnPhaseTransitions.transition(
                phase = TurnPhase.Active(TurnStage.GENERATING),
                event = TurnPhaseEvent.Fail(TurnFailureKind.StreamEndedWithoutTerminal),
            )

        assertEquals(
            TurnPhaseTransition.Applied(
                TurnPhase.Terminal(
                    TurnOutcome.Failed(
                        failureKind = TurnFailureKind.StreamEndedWithoutTerminal,
                        correlationId = null,
                    ),
                ),
            ),
            result,
        )
    }

    @Test
    fun `first terminal event wins and the second terminal event drops`() {
        val settled =
            TurnPhaseTransitions.transition(
                phase = TurnPhase.Active(TurnStage.GENERATING),
                event = TurnPhaseEvent.Finish,
            )
        assertEquals(
            TurnPhaseTransition.Applied(TurnPhase.Terminal(TurnOutcome.Finished)),
            settled,
        )

        val lateSaveFailure =
            TurnPhaseTransitions.transition(
                phase = TurnPhase.Terminal(TurnOutcome.Finished),
                event = TurnPhaseEvent.CompleteButNotSaved,
            )
        assertEquals(
            TurnPhaseTransition.Dropped(
                phase = TurnPhase.Terminal(TurnOutcome.Finished),
                event = TurnPhaseEvent.CompleteButNotSaved,
                reason = TurnPhaseDropReason.TERMINAL_PHASE,
            ),
            lateSaveFailure,
        )
    }

    companion object {
        private fun terminalOutcomes(): List<TurnOutcome> =
            listOf(
                TurnOutcome.Finished,
                TurnOutcome.Failed(
                    failureKind = TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN),
                    correlationId = "corr-1",
                ),
                TurnOutcome.Failed(failureKind = TurnFailureKind.StreamEndedWithoutTerminal),
                TurnOutcome.Cancelled,
                TurnOutcome.Interrupted,
                TurnOutcome.NotSaved,
            )

        private fun allEvents(): List<TurnPhaseEvent> =
            TurnStage.entries.map { TurnPhaseEvent.AdvanceTo(it) } +
                listOf(
                    TurnPhaseEvent.Finish,
                    TurnPhaseEvent.Fail(
                        failureKind = TurnFailureKind.Classified(ChatInferenceFailureKind.RATE_LIMITED),
                        correlationId = "corr-2",
                    ),
                    TurnPhaseEvent.Cancel,
                    TurnPhaseEvent.Interrupt,
                    TurnPhaseEvent.CompleteButNotSaved,
                )

        @JvmStatic
        private fun forwardOrSameStageMoves(): Stream<Arguments> =
            TurnStage.entries.flatMap { from ->
                TurnStage.entries
                    .filter { to -> to.ordinal >= from.ordinal }
                    .map { to -> Arguments.of(from, to) }
            }.stream()

        @JvmStatic
        private fun stageRegressions(): Stream<Arguments> =
            TurnStage.entries.flatMap { from ->
                TurnStage.entries
                    .filter { to -> to.ordinal < from.ordinal }
                    .map { to -> Arguments.of(from, to) }
            }.stream()

        @JvmStatic
        private fun terminalSettlements(): Stream<Arguments> {
            val settlements =
                listOf(
                    TurnPhaseEvent.Finish to TurnOutcome.Finished,
                    TurnPhaseEvent.Fail(
                        failureKind = TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN),
                        correlationId = "corr-1",
                    ) to
                        TurnOutcome.Failed(
                            failureKind = TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN),
                            correlationId = "corr-1",
                        ),
                    TurnPhaseEvent.Fail(
                        failureKind = TurnFailureKind.Classified(ChatInferenceFailureKind.RATE_LIMITED),
                    ) to
                        TurnOutcome.Failed(
                            failureKind = TurnFailureKind.Classified(ChatInferenceFailureKind.RATE_LIMITED),
                        ),
                    TurnPhaseEvent.Fail(
                        failureKind = TurnFailureKind.StreamEndedWithoutTerminal,
                    ) to
                        TurnOutcome.Failed(
                            failureKind = TurnFailureKind.StreamEndedWithoutTerminal,
                        ),
                    TurnPhaseEvent.Cancel to TurnOutcome.Cancelled,
                    TurnPhaseEvent.Interrupt to TurnOutcome.Interrupted,
                    TurnPhaseEvent.CompleteButNotSaved to TurnOutcome.NotSaved,
                )
            return TurnStage.entries.flatMap { stage ->
                settlements.map { (event, outcome) -> Arguments.of(stage, event, outcome) }
            }.stream()
        }

        @JvmStatic
        private fun terminalAbsorptions(): Stream<Arguments> =
            terminalOutcomes().flatMap { outcome ->
                allEvents().map { event -> Arguments.of(outcome, event) }
            }.stream()

        @JvmStatic
        private fun classifierKinds(): Stream<ChatInferenceFailureKind> =
            ChatInferenceFailureKind.entries.stream()
    }
}
