package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.openai.models.responses.ResponseStreamEvent

internal suspend fun OpenAiStreamHandlerContext.handleReasoningTextDelta(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val reasoningTextDelta = event.reasoningTextDelta().get()
    val text = reasoningTextDelta.deltaOrThrow()
    val key =
        streamPartKey(
            itemId = reasoningTextDelta.itemIdOrThrow(),
            outputIndex = reasoningTextDelta.outputIndexOrThrow(),
            contentIndex = reasoningTextDelta.contentIndexOrThrow(),
        )
    appendStreamDelta(state.reasoningTextByPart, key, text)
    state.emittedAny = true
    state.reasoningTextDeltaCount++
    emitEvent(InferenceEvent.Thinking(text, modelType))
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleReasoningTextDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val reasoningTextDone = event.reasoningTextDone().get()
    val key =
        streamPartKey(
            itemId = reasoningTextDone.itemIdOrThrow(),
            outputIndex = reasoningTextDone.outputIndexOrThrow(),
            contentIndex = reasoningTextDone.contentIndexOrThrow(),
        )
    val fallbackText =
        resolveNovelStreamText(
            parts = state.reasoningTextByPart,
            key = key,
            finalizedText = reasoningTextDone.textOrThrow(),
        )
    if (fallbackText.isNotEmpty()) {
        loggingPort.debug(
            tag,
            "Responses stream emitted reasoning_text.done fallback model=$modelId key=$key " +
                "chars=${fallbackText.length}",
        )
        state.emittedAny = true
        emitEvent(InferenceEvent.Thinking(fallbackText, modelType))
    }
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleReasoningSummaryTextDelta(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val reasoningSummaryTextDelta = event.reasoningSummaryTextDelta().get()
    val text = reasoningSummaryTextDelta.deltaOrThrow()
    val key =
        streamItemKey(
            itemId = reasoningSummaryTextDelta.itemIdOrThrow(),
            outputIndex = reasoningSummaryTextDelta.outputIndexOrThrow(),
        )
    appendStreamDelta(state.reasoningSummaryByPart, key, text)
    state.emittedAny = true
    state.reasoningSummaryDeltaCount++
    emitEvent(InferenceEvent.Thinking(text, modelType))
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleReasoningSummaryTextDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val reasoningSummaryTextDone = event.reasoningSummaryTextDone().get()
    val key =
        streamItemKey(
            itemId = reasoningSummaryTextDone.itemIdOrThrow(),
            outputIndex = reasoningSummaryTextDone.outputIndexOrThrow(),
        )
    val fallbackText =
        resolveNovelStreamText(
            parts = state.reasoningSummaryByPart,
            key = key,
            finalizedText = reasoningSummaryTextDone.textOrThrow(),
        )
    if (fallbackText.isNotEmpty()) {
        loggingPort.debug(
            tag,
            "Responses stream emitted reasoning_summary_text.done fallback model=$modelId " +
                "key=$key chars=${fallbackText.length}",
        )
        state.emittedAny = true
        emitEvent(InferenceEvent.Thinking(fallbackText, modelType))
    }
    return state
}
