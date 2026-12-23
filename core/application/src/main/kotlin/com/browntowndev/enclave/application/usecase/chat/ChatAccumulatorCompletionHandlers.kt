package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.artifact.mergeArtifactGenerationRequests
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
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
        getOrCreateAccumulator(state.modelType).clearStreamingContent()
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
            isComplete = true
            currentState = MessageState.COMPLETE
        }
    }

    internal suspend fun onBlocked(state: MessageGenerationState.Blocked) {
        getOrCreateAccumulator(state.modelType).apply {
            replaceContent("[Blocked: ${state.reason}]")
            isComplete = true
            currentState = MessageState.COMPLETE
        }
    }

    internal suspend fun onFailed(state: MessageGenerationState.Failed) {
        getOrCreateAccumulator(state.modelType).apply {
            // Record the typed classification only (ENC-275): rendered
            // copy is presentation's job, derived from these fields at
            // the display boundary. Accumulated content keeps whatever
            // partial streamed text was generated before the failure.
            val failure = ChatInferenceErrorClassifier.classify(state.error)
            failureErrorCategory = failure.category
            failureKind = failure.kind
            failureProviderDetail = failure.providerDetail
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
