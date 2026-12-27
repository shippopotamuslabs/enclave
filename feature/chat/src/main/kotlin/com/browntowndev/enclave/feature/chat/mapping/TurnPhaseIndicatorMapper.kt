package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.ThinkingDataUi

/**
 * The single derivation from turn phase to presentation activity
 * (ENC-1194 slice F): per-message [IndicatorState] and the screen-level
 * generating/stop flags. Nothing else derives indicator or activity
 * state; `TurnSession` is the sole phase writer and every site reads
 * the phase through here.
 *
 * Content refinements stay inside this mapper so visuals do not change:
 * a PROCESSING message with an open thinking segment shows Thinking,
 * and a GENERATING message awaiting its first token shows Processing.
 */
internal object TurnPhaseIndicatorMapper {
    /** Screen activity derived from the one active message's phase. */
    data class ScreenActivity(
        val isGenerating: Boolean,
        val canStop: Boolean,
    )

    /**
     * The phase to derive from: the stamped [phase] when present, else
     * the fallback read of the persisted [Message.messageState] (DB rows
     * and direct snapshot publishes carry no stamp). A COMPLETE row is
     * terminal: it never renders as generating.
     */
    fun effectivePhase(
        phase: TurnPhase?,
        message: Message,
    ): TurnPhase =
        phase ?: when (message.messageState) {
            MessageState.ENGINE_LOADING -> TurnPhase.Active(TurnStage.LOADING)
            MessageState.PROCESSING -> TurnPhase.Active(TurnStage.PROCESSING)
            MessageState.THINKING -> TurnPhase.Active(TurnStage.THINKING)
            MessageState.GENERATING -> TurnPhase.Active(TurnStage.GENERATING)
            MessageState.COMPLETE -> TurnPhase.Terminal(TurnOutcome.Finished)
        }

    fun indicatorStateFor(
        phase: TurnPhase?,
        message: Message,
    ): IndicatorState? {
        if (message.role == Role.USER) return IndicatorState.None
        return when (val effective = effectivePhase(phase, message)) {
            is TurnPhase.Terminal -> IndicatorState.Complete(thinkingData = thinkingDataOrNull(message))
            is TurnPhase.Active ->
                when (effective.stage) {
                    TurnStage.LOADING -> IndicatorState.EngineLoading
                    TurnStage.PROCESSING ->
                        if (message.hasOpenThinkingTranscriptSegment()) {
                            thinkingIndicatorState(message)
                        } else {
                            IndicatorState.Processing
                        }

                    TurnStage.THINKING -> thinkingIndicatorState(message)
                    TurnStage.GENERATING ->
                        if (awaitingFirstToken(message)) {
                            IndicatorState.Processing
                        } else {
                            IndicatorState.Generating(thinkingData = thinkingDataOrNull(message))
                        }
                }
        }
    }

    /**
     * Screen flags from the active message's phase (E22): generating
     * means the phase is Active; stop is available only past engine
     * loading. No active phase means idle, and idle keeps stop enabled
     * (the pre-existing [com.browntowndev.enclave.feature.chat.ChatUiState]
     * default).
     */
    fun screenActivityFor(activePhase: TurnPhase?): ScreenActivity =
        when (activePhase) {
            is TurnPhase.Active ->
                ScreenActivity(
                    isGenerating = true,
                    canStop = activePhase.stage != TurnStage.LOADING,
                )

            else ->
                ScreenActivity(
                    isGenerating = false,
                    canStop = true,
                )
        }

    private fun awaitingFirstToken(message: Message): Boolean =
        message.content.text.isBlank() &&
            message.thinkingRaw.isNullOrBlank() &&
            !message.hasOpenThinkingTranscriptSegment()

    private fun thinkingDataOrNull(message: Message): ThinkingDataUi? {
        val raw = message.thinkingRaw
        val duration = aggregateThinkingDurationSeconds(message)
        if (raw.isNullOrBlank() || duration == null) return null
        return ThinkingDataUi(
            thinkingDurationSeconds = duration,
            thinkingRaw = raw,
            thinkingStartTime = message.thinkingStartTime ?: 0L,
        )
    }

    private fun thinkingIndicatorState(message: Message): IndicatorState.Thinking {
        val duration = aggregateThinkingDurationSeconds(message)
        return IndicatorState.Thinking(
            thinkingRaw = message.thinkingRaw ?: "",
            thinkingDurationSeconds = duration ?: 0L,
            thinkingStartTime = message.thinkingStartTime ?: 0L,
        )
    }

    private fun Message.hasOpenThinkingTranscriptSegment(): Boolean {
        val last = transcriptSegments.lastOrNull() as? MessageTranscriptSegment.Thinking ?: return false
        return last.thinkingEndTime == null
    }
}
