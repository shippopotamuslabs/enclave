package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnLifecycleEvent

/**
 * ENC-1239 (F2): the single two-way mapping between provider [InferenceEvent]s
 * emitted inside a model turn and the domain [AgentModelTurnLifecycleEvent]s
 * that ride the token channel. Colocated so the two directions cannot drift.
 * [map] is exhaustive over [InferenceEvent]: a future variant fails to
 * compile until it is deliberately routed.
 */
internal object RustLoopLifecycleEventMapper {
    sealed interface Route {
        /** Forward through the caller's lifecycle callback (the token channel). */
        data class Mapped(
            val event: AgentModelTurnLifecycleEvent,
        ) : Route

        /** Deliberately direct-sent via the host's legacy send; see [map]. */
        data object Direct : Route
    }

    fun map(event: InferenceEvent): Route =
        when (event) {
            is InferenceEvent.EngineLoading ->
                Route.Mapped(AgentModelTurnLifecycleEvent.EngineLoading(event.modelType))
            is InferenceEvent.Processing ->
                Route.Mapped(AgentModelTurnLifecycleEvent.Processing(event.modelType))
            is InferenceEvent.AnswerStreamBoundary ->
                Route.Mapped(AgentModelTurnLifecycleEvent.AnswerStreamBoundary(event.modelType))
            is InferenceEvent.TelemetryCaptured ->
                Route.Mapped(
                    AgentModelTurnLifecycleEvent.TelemetryCaptured(event.telemetry, event.modelType),
                )
            // Deliberately direct-sent. Token variants never legitimately
            // arrive here (they use the token callbacks); the rest are
            // turn-level signals owned by the collecting service, not the
            // model turn, so none of them can overtake streamed tokens.
            is InferenceEvent.Thinking,
            is InferenceEvent.PartialResponse,
            is InferenceEvent.WebSearchResults,
            is InferenceEvent.Artifacts,
            is InferenceEvent.Media,
            is InferenceEvent.CompactionApplied,
            is InferenceEvent.PreCompact,
            is InferenceEvent.PostCompact,
            is InferenceEvent.ToolCallsStarted,
            is InferenceEvent.ToolCallFinished,
            is InferenceEvent.ToolRepaired,
            is InferenceEvent.ModelApiRetryScheduled,
            is InferenceEvent.Finished,
            is InferenceEvent.SafetyBlocked,
            is InferenceEvent.Error,
            -> Route.Direct
        }

    fun toInferenceEvent(event: AgentModelTurnLifecycleEvent): InferenceEvent =
        when (event) {
            is AgentModelTurnLifecycleEvent.EngineLoading ->
                InferenceEvent.EngineLoading(event.modelType)
            is AgentModelTurnLifecycleEvent.Processing ->
                InferenceEvent.Processing(event.modelType)
            is AgentModelTurnLifecycleEvent.AnswerStreamBoundary ->
                InferenceEvent.AnswerStreamBoundary(event.modelType)
            is AgentModelTurnLifecycleEvent.TelemetryCaptured ->
                InferenceEvent.TelemetryCaptured(event.telemetry, event.modelType)
        }
}
