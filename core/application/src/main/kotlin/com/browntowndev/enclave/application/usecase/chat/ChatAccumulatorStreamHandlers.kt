package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.inference.ModelType

internal class ChatAccumulatorStreamHandlers(
    private val getOrCreateAccumulator: suspend (ModelType) -> MessageAccumulator,
) {
    /** Stream-accumulation states (engine loading through attached sources). */
    internal suspend fun reduceStreamState(state: MessageGenerationState) {
        when (state) {
            is MessageGenerationState.EngineLoading -> onEngineLoading(state)
            is MessageGenerationState.Processing -> onProcessing(state)
            is MessageGenerationState.ThinkingLive -> onThinkingLive(state)
            is MessageGenerationState.AnswerStreamBoundary -> onAnswerStreamBoundary(state)
            is MessageGenerationState.GeneratingText -> onGeneratingText(state)
            is MessageGenerationState.WebSearchSourcesAttached -> onWebSearchSourcesAttached(state)
            is MessageGenerationState.ToolCallsStarted -> onToolCallsStarted(state)
            is MessageGenerationState.ToolCallFinished -> onToolCallFinished(state)
            else -> Unit
        }
    }

    internal suspend fun onEngineLoading(state: MessageGenerationState.EngineLoading) {
        getOrCreateAccumulator(state.modelType).currentState = MessageState.ENGINE_LOADING
    }

    internal suspend fun onProcessing(state: MessageGenerationState.Processing) {
        applyProcessing(getOrCreateAccumulator(state.modelType))
    }

    internal suspend fun onThinkingLive(state: MessageGenerationState.ThinkingLive) {
        getOrCreateAccumulator(state.modelType).apply {
            appendThinking(state.thinkingChunk)
            currentState = MessageState.THINKING
        }
    }

    internal suspend fun onAnswerStreamBoundary(state: MessageGenerationState.AnswerStreamBoundary) {
        getOrCreateAccumulator(state.modelType).markAnswerStreamBoundaryIfNeeded()
    }

    internal suspend fun onGeneratingText(state: MessageGenerationState.GeneratingText) {
        getOrCreateAccumulator(state.modelType).apply {
            appendContent(state.textDelta)
            currentState = MessageState.GENERATING
        }
    }

    internal suspend fun onWebSearchSourcesAttached(state: MessageGenerationState.WebSearchSourcesAttached) {
        getOrCreateAccumulator(state.modelType).apply {
            webSearchSources.addAll(state.sources)
        }
    }

    internal suspend fun onToolCallsStarted(state: MessageGenerationState.ToolCallsStarted) {
        getOrCreateAccumulator(state.modelType).apply {
            appendToolCallsStarted(state.calls)
            currentState = MessageState.PROCESSING
        }
    }

    internal suspend fun onToolCallFinished(state: MessageGenerationState.ToolCallFinished) {
        getOrCreateAccumulator(state.modelType).apply {
            finishToolCall(
                callId = state.callId,
                toolName = state.toolName,
                resultJson = state.resultJson,
                softFailure = state.softFailure,
                truncated = state.truncated,
                durationMs = state.durationMs,
            )
        }
    }
}
