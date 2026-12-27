package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.chat.resolvedTurnPhase
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.ThinkingDataUi

/** Maps a turn phase to indicator and screen activity state. */
internal object TurnPhaseIndicatorMapper {
    /** Screen activity derived from the one active message's phase. */
    data class ScreenActivity(
        val isGenerating: Boolean,
        val canStop: Boolean,
    )

    /** Effective phase: stamped phase wins, except a durable terminal row is terminal. */
    fun effectivePhase(
        phase: TurnPhase?,
        message: Message,
    ): TurnPhase = resolvedTurnPhase(phase, message.messageState, message.failureKind)

    fun indicatorStateFor(
        phase: TurnPhase?,
        message: Message,
    ): IndicatorState? = indicatorStateForPhase(effectivePhase(phase, message), message)

    fun indicatorStateForPhase(
        effective: TurnPhase,
        message: Message,
    ): IndicatorState? {
        if (message.role == Role.USER) return IndicatorState.None
        return when (effective) {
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

    /** Screen flags: Active means generating; stop is available only past engine loading. */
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
