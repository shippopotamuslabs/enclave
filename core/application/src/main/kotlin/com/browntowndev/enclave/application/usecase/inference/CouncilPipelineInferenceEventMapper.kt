package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import kotlinx.coroutines.CancellationException
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.inference.InferenceEventBus

object CouncilPipelineInferenceEventMapper {
    suspend fun handlePipelineInferenceEvent(
        event: InferenceEvent,
        chatId: String,
        step: PipelineStep,
        inferenceEventBus: InferenceEventBus,
        onState: suspend (MessageGenerationState) -> Unit = {},
    ) {
        suspend fun emit(state: MessageGenerationState) {
            inferenceEventBus.tryEmitPipelineState(chatId, state)
            onState(state)
        }
        // Streamed-text lifecycle and tool-batch events are surfaced;
        // engine/compaction/tool-attachment events are intentionally ignored here.
        when (event) {
            is InferenceEvent.Thinking -> {
                emit(
                    MessageGenerationState.ThinkingLive(
                        event.chunk,
                        CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            }
            is InferenceEvent.PartialResponse -> {
                emit(
                    MessageGenerationState.GeneratingText(
                        event.chunk,
                        CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            }
            is InferenceEvent.AnswerStreamBoundary ->
                emit(
                    MessageGenerationState.AnswerStreamBoundary(
                        CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            is InferenceEvent.ToolCallsStarted, is InferenceEvent.ToolCallFinished ->
                emitToolBatchEvent(event, step) { state -> emit(state) }
            is InferenceEvent.ModelApiRetryScheduled ->
                emit(
                    MessageGenerationState.ModelApiRetryScheduled(
                        attempt = event.attempt,
                        maxAttempts = event.maxAttempts,
                        delayMs = event.delayMs,
                        modelType = CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            is InferenceEvent.SafetyBlocked -> {
                emit(
                    MessageGenerationState.Blocked(
                        event.reason,
                        CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
                throw CancellationException("Content blocked: ${event.reason}")
            }
            is InferenceEvent.Error -> {
                throw event.cause
            }
            else -> Unit
        }
    }

    private suspend fun emitToolBatchEvent(
        event: InferenceEvent,
        step: PipelineStep,
        emit: suspend (MessageGenerationState) -> Unit,
    ) {
        val modelType = CouncilPipelineStepSupport.getModelTypeForStep(step)
        val state =
            when (event) {
                is InferenceEvent.ToolCallsStarted ->
                    MessageGenerationState.ToolCallsStarted(calls = event.calls, modelType = modelType)
                is InferenceEvent.ToolCallFinished ->
                    MessageGenerationState.ToolCallFinished(
                        callId = event.callId,
                        toolName = event.toolName,
                        resultJson = event.resultJson,
                        softFailure = event.softFailure,
                        truncated = event.truncated,
                        durationMs = event.durationMs,
                        modelType = modelType,
                    )
                else -> return
            }
        emit(state)
    }
}
