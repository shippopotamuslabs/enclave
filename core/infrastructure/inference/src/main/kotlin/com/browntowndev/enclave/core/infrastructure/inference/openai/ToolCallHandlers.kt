package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.openai.models.responses.ResponseOutputItem
import com.openai.models.responses.ResponseStreamEvent

internal fun OpenAiStreamHandlerContext.handleFunctionCallArgumentsDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val functionCallDone = event.functionCallArgumentsDone().get()
    val cachedFunctionCall = state.capturedFunctionCallByKey[functionCallDone.itemIdOrThrow()]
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
        functionCallDone.arguments().orElse(null)
            ?: cachedFunctionCall?.argumentsJson
            ?: throw IllegalStateException(
                "Function call done event missing arguments provider=$provider model=$modelId",
            )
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
    state.providerToolCallIds += cachedFunctionCall?.callId ?: functionCallDone.itemIdOrThrow()
    state.providerToolItemIds += cachedFunctionCall?.itemId ?: functionCallDone.itemIdOrThrow()
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleOutputItemAdded(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    captureFunctionCallMetadata(event.outputItemAdded().get().itemOrThrow(), state.capturedFunctionCallByKey)
    return state
}

internal suspend fun OpenAiStreamHandlerContext.handleOutputItemDone(
    event: ResponseStreamEvent,
    state: StreamState,
): StreamState {
    val item = event.outputItemDone().get().itemOrThrow()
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
    val itemId = functionCall.id().orElseGet { functionCall.callIdOrThrow() }
    val captured =
        CapturedFunctionCall(
            itemId = itemId,
            callId = functionCall.callIdOrThrow(),
            toolName = functionCall.nameOrThrow(),
            argumentsJson = functionCall.argumentsOrThrow(),
        )
    sink[itemId] = captured
    sink[functionCall.callIdOrThrow()] = captured
}
