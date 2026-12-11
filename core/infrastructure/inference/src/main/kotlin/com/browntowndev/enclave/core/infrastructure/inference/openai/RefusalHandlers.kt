package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.openai.models.responses.ResponseStreamEvent

internal suspend fun OpenAiStreamHandlerContext.handleRefusalDelta(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val refusalTextDelta = event.refusalDelta().get()
    val text = refusalTextDelta.deltaOrThrow()
    val key =
        streamPartKey(
            itemId = refusalTextDelta.itemIdOrThrow(),
            outputIndex = refusalTextDelta.outputIndexOrThrow(),
            contentIndex = refusalTextDelta.contentIndexOrThrow(),
        )
    appendStreamDelta(state.refusalTextByPart, key, text)
    state.streamedAssistantMessage.append(text)
    state.emittedAny = true
    state.refusalTextDeltaCount++
    emitEvent(InferenceEvent.PartialResponse(text, modelType))
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleRefusalDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val refusalTextDone = event.refusalDone().get()
    val key =
        streamPartKey(
            itemId = refusalTextDone.itemIdOrThrow(),
            outputIndex = refusalTextDone.outputIndexOrThrow(),
            contentIndex = refusalTextDone.contentIndexOrThrow(),
        )
    val fallbackText =
        resolveNovelStreamText(
            parts = state.refusalTextByPart,
            key = key,
            finalizedText = refusalTextDone.refusalOrThrow(),
        )
    if (fallbackText.isNotEmpty()) {
        loggingPort.debug(
            tag,
            "Responses stream emitted refusal.done fallback model=$modelId key=$key " +
                "chars=${fallbackText.length}",
        )
        state.streamedAssistantMessage.append(fallbackText)
        state.emittedAny = true
        emitEvent(InferenceEvent.PartialResponse(fallbackText, modelType))
    }
    return state
}
