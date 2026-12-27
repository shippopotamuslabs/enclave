package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.FlowCollector

/** Emits pre-retrieved web sources before the turn streams, when any were gathered. */
internal suspend fun FlowCollector<MessageGenerationState>.emitPreRetrievalSources(
    sources: List<com.browntowndev.enclave.domain.model.chat.WebSearchSource>,
    modelType: ModelType,
) {
    if (sources.isNotEmpty()) {
        emit(
            MessageGenerationState.WebSearchSourcesAttached(
                sources,
                modelType,
            ),
        )
    }
}

/**
 * Maps one inference event to its generation state (null for internal-only events:
 * compaction lifecycle and tool repair are not surfaced downstream). Thinking
 * chunks carry the turn's [modelType], matching the streamed-turn contract.
 */
internal fun mapEvent(
    event: InferenceEvent,
    modelType: ModelType,
): MessageGenerationState? =
    mapLifecycleEvent(
        event = event,
        modelType = modelType,
    ) ?: mapContentEvent(event) ?: mapTerminalEvent(event)

/** Lifecycle/stream-start events; null when [event] is not one. */
internal fun mapLifecycleEvent(
    event: InferenceEvent,
    modelType: ModelType,
): MessageGenerationState? =
    when (event) {
        is InferenceEvent.EngineLoading ->
            MessageGenerationState.EngineLoading(event.modelType)

        is InferenceEvent.Processing ->
            MessageGenerationState.Processing(event.modelType)

        is InferenceEvent.Thinking ->
            MessageGenerationState.ThinkingLive(event.chunk, modelType)

        is InferenceEvent.PartialResponse ->
            MessageGenerationState.GeneratingText(event.chunk, event.modelType)

        is InferenceEvent.AnswerStreamBoundary ->
            MessageGenerationState.AnswerStreamBoundary(event.modelType)

        else -> null
    }

/** Attached-content events (sources, artifacts, media, retry, telemetry); null otherwise. */
internal fun mapContentEvent(event: InferenceEvent): MessageGenerationState? =
    when (event) {
        is InferenceEvent.WebSearchResults ->
            MessageGenerationState.WebSearchSourcesAttached(event.sources, event.modelType)

        is InferenceEvent.Artifacts ->
            MessageGenerationState.ArtifactsAttached(event.artifacts, event.modelType)

        is InferenceEvent.Media ->
            MessageGenerationState.MediaAttached(
                mediaUris = event.mediaUris,
                mediaIds = event.mediaIds,
                mediaTypes = event.mediaTypes,
                prompts = event.prompts,
                modelType = event.modelType,
            )

        is InferenceEvent.ModelApiRetryScheduled ->
            MessageGenerationState.ModelApiRetryScheduled(
                attempt = event.attempt,
                maxAttempts = event.maxAttempts,
                delayMs = event.delayMs,
                modelType = event.modelType,
            )

        is InferenceEvent.TelemetryCaptured ->
            MessageGenerationState.TelemetryCaptured(
                telemetry = event.telemetry,
                modelType = event.modelType,
            )

        is InferenceEvent.ToolCallsStarted ->
            MessageGenerationState.ToolCallsStarted(
                calls = event.calls,
                modelType = event.modelType,
            )

        is InferenceEvent.ToolCallFinished ->
            MessageGenerationState.ToolCallFinished(
                callId = event.callId,
                toolName = event.toolName,
                resultJson = event.resultJson,
                softFailure = event.softFailure,
                truncated = event.truncated,
                durationMs = event.durationMs,
                modelType = event.modelType,
            )

        else -> null
    }

/** Terminal events (finished, blocked, failed); null otherwise. */
internal fun mapTerminalEvent(event: InferenceEvent): MessageGenerationState? =
    when (event) {
        is InferenceEvent.Finished ->
            MessageGenerationState.Finished(event.modelType)

        is InferenceEvent.SafetyBlocked ->
            MessageGenerationState.Blocked(event.reason, event.modelType)

        is InferenceEvent.Error ->
            MessageGenerationState.Failed(event.cause, event.modelType)

        else -> null
    }
