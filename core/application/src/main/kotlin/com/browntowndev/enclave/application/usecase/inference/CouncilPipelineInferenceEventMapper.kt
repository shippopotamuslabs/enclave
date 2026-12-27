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
        // Only streamed-text lifecycle events are surfaced; engine/compaction/
        // tool-attachment/result events are intentionally ignored here.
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
}
