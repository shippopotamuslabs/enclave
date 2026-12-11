package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.openai.models.responses.ResponseStreamEvent

internal suspend fun OpenAiStreamHandlerContext.handleOutputTextDelta(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val outputTextDelta = event.outputTextDelta().get()
    val text = outputTextDelta.deltaOrThrow()
    val key =
        streamPartKey(
            itemId = outputTextDelta.itemIdOrThrow(),
            outputIndex = outputTextDelta.outputIndexOrThrow(),
            contentIndex = outputTextDelta.contentIndexOrThrow(),
        )
    appendStreamDelta(state.outputTextByPart, key, text)
    state.streamedAssistantMessage.append(text)
    state.emittedAny = true
    state.outputTextDeltaCount++
    emitEvent(InferenceEvent.PartialResponse(text, modelType))
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleOutputTextDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val outputTextDone = event.outputTextDone().get()
    val key =
        streamPartKey(
            itemId = outputTextDone.itemIdOrThrow(),
            outputIndex = outputTextDone.outputIndexOrThrow(),
            contentIndex = outputTextDone.contentIndexOrThrow(),
        )
    val fallbackText =
        resolveNovelStreamText(
            parts = state.outputTextByPart,
            key = key,
            finalizedText = outputTextDone.textOrThrow(),
        )
    if (fallbackText.isNotEmpty()) {
        loggingPort.debug(
            tag,
            "Responses stream emitted output_text.done fallback model=$modelId key=$key " +
                "chars=${fallbackText.length}",
        )
        state.streamedAssistantMessage.append(fallbackText)
        state.emittedAny = true
        emitEvent(InferenceEvent.PartialResponse(fallbackText, modelType))
    }
    return state
}
