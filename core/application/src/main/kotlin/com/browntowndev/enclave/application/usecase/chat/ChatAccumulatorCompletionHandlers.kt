package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.artifact.mergeArtifactGenerationRequests
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.inference.ModelType

internal class ChatAccumulatorCompletionHandlers(
    private val getOrCreateAccumulator: suspend (ModelType) -> MessageAccumulator,
    private val flagCompletedButNotSaved: () -> Unit,
    private val _messages: Map<MessageId, MessageAccumulator>,
) {
    /** Attached-content and terminal states (artifacts through failure). */
    internal suspend fun reduceCompletionState(state: MessageGenerationState) {
        when (state) {
            is MessageGenerationState.ArtifactsAttached -> onArtifactsAttached(state)
            is MessageGenerationState.MediaAttached -> onMediaAttached(state)
            is MessageGenerationState.TelemetryCaptured -> onTelemetryCaptured(state)
            is MessageGenerationState.ModelApiRetryScheduled -> onModelApiRetryScheduled(state)
            is MessageGenerationState.StepCompleted,
            is MessageGenerationState.Finished,
            -> onStepOrFinished(state)

            is MessageGenerationState.Blocked -> onBlocked(state)
            is MessageGenerationState.Failed -> onFailed(state)
            else -> Unit
        }
    }

    internal suspend fun onArtifactsAttached(state: MessageGenerationState.ArtifactsAttached) {
        getOrCreateAccumulator(state.modelType).apply {
            val merged = mergeArtifactGenerationRequests(artifacts.toList(), state.artifacts)
            artifacts.clear()
            artifacts.addAll(merged)
        }
    }

    internal suspend fun onMediaAttached(state: MessageGenerationState.MediaAttached) {
        addMediaIfAbsent(
            accumulator = getOrCreateAccumulator(state.modelType),
            mediaUris = state.mediaUris,
            mediaIds = state.mediaIds,
            mediaTypes = state.mediaTypes,
            prompts = state.prompts,
        )
    }

    internal suspend fun onTelemetryCaptured(state: MessageGenerationState.TelemetryCaptured) {
        getOrCreateAccumulator(state.modelType).addTelemetry(state.telemetry)
    }

    internal suspend fun onModelApiRetryScheduled(state: MessageGenerationState.ModelApiRetryScheduled) {
        getOrCreateAccumulator(state.modelType).closeOpenSegmentForRetry()
    }

    /** Step completion and finish both mark the accumulator complete. */
    internal suspend fun onStepOrFinished(state: MessageGenerationState) {
        val modelType =
            when (state) {
                is MessageGenerationState.StepCompleted -> state.modelType
                is MessageGenerationState.Finished -> state.modelType
                else -> return
            }
        getOrCreateAccumulator(modelType).apply {
            finalizeRunningToolCalls()
            isComplete = true
            currentState = MessageState.COMPLETE
        }
    }

    internal suspend fun onBlocked(state: MessageGenerationState.Blocked) {
        getOrCreateAccumulator(state.modelType).apply {
            finalizeRunningToolCalls(ToolCallStatus.CANCELLED)
            // Never write blocked/error text into message content or storage.
            failureErrorCategory = ChatInferenceErrorCategory.GENERIC
            failureKind = ChatInferenceFailureKind.TOOL_BLOCKED
            failureCorrelationId = null
            isComplete = true
            currentState = MessageState.COMPLETE
        }
    }

    internal suspend fun onFailed(state: MessageGenerationState.Failed) {
        getOrCreateAccumulator(state.modelType).apply {
            finalizeRunningToolCalls()
            val failure = ChatInferenceErrorClassifier.classify(state.error)
            failureErrorCategory = failure.category
            failureKind = failure.kind
            failureCorrelationId = failure.correlationId
            isComplete = true
            currentState = MessageState.COMPLETE
        }
    }

    internal suspend fun onCompletedButNotSaved(state: MessageGenerationState.CompletedButNotSaved) {
        // Persistence failed for the whole turn, so every accumulated
        // message is flagged not-saved while keeping its generated content.
        if (_messages.isEmpty()) {
            getOrCreateAccumulator(state.modelType)
        }
        flagCompletedButNotSaved()
    }
}
