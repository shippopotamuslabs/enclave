package com.browntowndev.enclave.feature.inference.openai

import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.openai.models.responses.ResponseOutputItem
import com.openai.models.responses.ResponseStreamEvent

internal fun OpenAiStreamHandlerContext.handleFunctionCallArgumentsDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val functionCallDone = event.functionCallArgumentsDone().get()
    val cachedFunctionCall = state.capturedFunctionCallByKey[functionCallDone.itemId()]
    // openai-java 4.119 dropped `name` from ResponseFunctionCallArgumentsDoneEvent;
    // resolve the tool name from the captured function-call metadata instead.
    val toolName =
        cachedFunctionCall?.toolName
            ?: run {
                val defaultTool = ToolDefinition.WEB_SEARCH.name
                loggingPort.warning(
                    tag,
                    "Function call done event missing name provider=$provider model=$modelId; " +
                        "defaulting to $defaultTool.",
                )
                defaultTool
            }
    val argumentsJson =
        runCatching { functionCallDone.arguments() }
            .getOrElse { error ->
                cachedFunctionCall?.argumentsJson?.let { return@getOrElse it }
                throw IllegalStateException(
                    "Function call done event missing arguments provider=$provider model=$modelId",
                    error,
                )
            }
    state.toolCallRequests +=
        ToolCallRequest(
            toolName = toolName,
            argumentsJson = argumentsJson,
            provider = provider,
            modelType = modelType,
            modelId = modelId,
            chatId = chatId,
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
        )
    state.providerToolCallIds += cachedFunctionCall?.callId ?: functionCallDone.itemId()
    state.providerToolItemIds += cachedFunctionCall?.itemId ?: functionCallDone.itemId()
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleOutputItemAdded(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    captureFunctionCallMetadata(event.outputItemAdded().get().item(), state.capturedFunctionCallByKey)
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleOutputItemDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val item = event.outputItemDone().get().item()
    captureFunctionCallMetadata(item, state.capturedFunctionCallByKey)
    reconcileAssistantMessageOutputItem(
        item = item,
        state = state,
        source = "output_item.done",
    )
    return state
}

private fun captureFunctionCallMetadata(
    item: ResponseOutputItem,
    sink: MutableMap<String, CapturedFunctionCall>,
) {
    if (!item.isFunctionCall()) return
    val functionCall = item.asFunctionCall()
    val itemId = functionCall.id().orElse(functionCall.callId())
    val captured =
        CapturedFunctionCall(
            itemId = itemId,
            callId = functionCall.callId(),
            toolName = functionCall.name(),
            argumentsJson = functionCall.arguments(),
        )
    sink[itemId] = captured
    sink[functionCall.callId()] = captured
}
