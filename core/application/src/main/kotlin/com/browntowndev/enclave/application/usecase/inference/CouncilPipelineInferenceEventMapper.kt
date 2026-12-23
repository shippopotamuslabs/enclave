package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import kotlinx.coroutines.CancellationException
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.inference.InferenceEventBus

object CouncilPipelineInferenceEventMapper {
    fun handlePipelineInferenceEvent(
        event: InferenceEvent,
        chatId: String,
        step: PipelineStep,
        inferenceEventBus: InferenceEventBus,
        onPartialChunk: (String) -> Unit,
    ) {
        // Only streamed-text lifecycle events are surfaced; engine/compaction/
        // tool-attachment/result events are intentionally ignored here.
        when (event) {
            is InferenceEvent.Thinking -> {
                inferenceEventBus.tryEmitPipelineState(
                    chatId,
                    MessageGenerationState.ThinkingLive(
                        event.chunk,
                        CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            }
            is InferenceEvent.PartialResponse -> {
                onPartialChunk(event.chunk)
                inferenceEventBus.tryEmitPipelineState(
                    chatId,
                    MessageGenerationState.GeneratingText(
                        event.chunk,
                        CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            }
            is InferenceEvent.AnswerStreamBoundary ->
                inferenceEventBus.tryEmitPipelineState(
                    chatId,
                    MessageGenerationState.AnswerStreamBoundary(
                        CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            is InferenceEvent.ModelApiRetryScheduled ->
                inferenceEventBus.tryEmitPipelineState(
                    chatId,
                    MessageGenerationState.ModelApiRetryScheduled(
                        attempt = event.attempt,
                        maxAttempts = event.maxAttempts,
                        delayMs = event.delayMs,
                        modelType = CouncilPipelineStepSupport.getModelTypeForStep(step),
                    ),
                )
            is InferenceEvent.SafetyBlocked -> {
                inferenceEventBus.tryEmitPipelineState(
                    chatId,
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
