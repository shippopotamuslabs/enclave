package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.util.Clock

internal class ChatGenerationAccumulatorManager(
    private val mode: Mode,
    private val chatId: ChatId,
    private val userMessageId: MessageId,
    private val defaultAssistantMessageId: MessageId,
    private val chatRepository: ChatPort,
    private val clock: Clock,
) {
    private val assistantMessageIds = mutableMapOf(ModelType.DRAFT_ONE to defaultAssistantMessageId)
    private val _messages = mutableMapOf<MessageId, MessageAccumulator>()

    internal val messages: Map<MessageId, MessageAccumulator>
        get() = _messages

    private val streamHandlers =
        ChatAccumulatorStreamHandlers(getOrCreateAccumulator = { modelType -> getOrCreateAccumulator(modelType) })
    private val completionHandlers =
        ChatAccumulatorCompletionHandlers(
            getOrCreateAccumulator = { modelType -> getOrCreateAccumulator(modelType) },
            flagCompletedButNotSaved = { flagCompletedButNotSaved() },
            _messages = _messages,
        )

    suspend fun reduce(state: MessageGenerationState): AccumulatedMessages {
        when (state) {
            is MessageGenerationState.CompletedButNotSaved -> completionHandlers.onCompletedButNotSaved(state)

            is MessageGenerationState.EngineLoading,
            is MessageGenerationState.Processing,
            is MessageGenerationState.ThinkingLive,
            is MessageGenerationState.AnswerStreamBoundary,
            is MessageGenerationState.GeneratingText,
            is MessageGenerationState.WebSearchSourcesAttached,
            is MessageGenerationState.ToolCallsStarted,
            is MessageGenerationState.ToolCallFinished,
            -> streamHandlers.reduceStreamState(state)

            else -> completionHandlers.reduceCompletionState(state)
        }

        return toMessagesState()
    }

    /**
     * Reconciles the internal state with a snapshot from the ActiveChatTurnSnapshotPort.
     * This is crucial for capturing out-of-band events like artifact attachments that
     * happen directly via the snapshot port rather than as inference events.
     */
    suspend fun reconcileWithSnapshot(snapshot: AccumulatedMessages) {
        snapshot.messages.forEach { (messageId, messageSnapshot) ->
            // Find or create the accumulator for this message
            val accumulator =
                accumulatorForSnapshot(
                    messageId = messageId,
                    snapshot = messageSnapshot,
                )

            if (messageSnapshot.transcriptSegments.isNotEmpty()) {
                accumulator.restoreTranscriptSegments(messageSnapshot.transcriptSegments)
            }

            syncSnapshotArtifacts(
                accumulator = accumulator,
                snapshot = messageSnapshot,
            )
            syncSnapshotSources(
                accumulator = accumulator,
                snapshot = messageSnapshot,
            )
            addMediaIfAbsent(
                accumulator = accumulator,
                mediaUris = messageSnapshot.generatedMediaUris,
                mediaIds = messageSnapshot.generatedMediaAssetIds,
                mediaTypes = messageSnapshot.generatedMediaTypes,
                prompts = messageSnapshot.generatedMediaPrompts,
            )

            messageSnapshot.telemetryRows.forEach { row ->
                accumulator.addTelemetryIfAbsent(row)
            }
        }
    }

    /** Finds the accumulator for [messageId], creating it seeded from [snapshot] when absent. */
    private fun accumulatorForSnapshot(
        messageId: MessageId,
        snapshot: MessageSnapshot,
    ): MessageAccumulator =
        _messages.getOrPut(messageId) {
            MessageAccumulator(
                messageId = messageId,
                modelType = snapshot.modelType,
                pipelineStep = snapshot.pipelineStep,
                clock = clock,
            ).apply {
                content.append(snapshot.content)
                thinkingRaw.append(snapshot.thinkingRaw)
                thinkingStartTime = snapshot.thinkingStartTime
                thinkingEndTime = snapshot.thinkingEndTime
                isComplete = snapshot.isComplete
                currentState = snapshot.messageState
                failureErrorCategory = snapshot.failureErrorCategory
                // Projector snapshots carry the kind as a code only (slice G);
                // parse it back so a reconciled FAILED snapshot re-persists
                // as FAILED + kind through the accumulator path.
                failureKind =
                    snapshot.failureKind
                        ?: snapshot.failureKindCode?.let { code ->
                            com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind.entries
                                .firstOrNull { it.name.equals(code, ignoreCase = true) }
                        }
                failureCorrelationId = snapshot.failureCorrelationId
                completedButNotSaved = snapshot.completedButNotSaved
            }
        }

    /** Finalizes stranded RUNNING tool calls on one accumulator (terminal settle). */
    fun finalizeRunningToolCalls(
        messageId: MessageId,
        status: ToolCallStatus,
    ) {
        _messages[messageId]?.finalizeRunningToolCalls(status)
    }

    fun toMessagesState(): AccumulatedMessages =
        AccumulatedMessages(
            messages = _messages.mapValues { (_, accumulator) -> accumulator.toSnapshot() },
        )

    /**
     * Flags every non-failed accumulator as completed-but-not-saved after a
     * failed final persist. Callers gate this to successful turns; failed
     * accumulators keep their failure semantics and are never flagged.
     */
    suspend fun markCompletedButNotSaved(): AccumulatedMessages {
        if (_messages.isEmpty()) {
            getOrCreateAccumulator(defaultModelTypeForMode(mode))
        }
        flagCompletedButNotSaved()
        return toMessagesState()
    }

    private fun flagCompletedButNotSaved() {
        _messages.values.forEach { accumulator ->
            if (accumulator.failureErrorCategory == null) {
                accumulator.completedButNotSaved = true
                accumulator.isComplete = true
                accumulator.currentState = MessageState.COMPLETE
            }
        }
    }

    /**
     * Marks web search sources as extracted for the given URLs across all accumulators.
     * Called when the extract tool completes so the UI reflects the read status immediately.
     */
    fun markWebSearchSourcesExtracted(urls: List<String>) {
        _messages.values.forEach { accumulator ->
            val updatedSources =
                accumulator.webSearchSources.map { source ->
                    if (source.url in urls) source.copy(extracted = true) else source
                }
            accumulator.webSearchSources.clear()
            accumulator.webSearchSources.addAll(updatedSources)
        }
    }

    /**
     * Canonical modelType -> messageId lookup, without creating anything.
     * Non-council modes route every model type to the one default assistant
     * message. Council mode returns the mapped id for [modelType], or null
     * when no message exists for it yet (the first state for that model type
     * creates it through [getOrCreateAccumulator] during reduce).
     */
    fun messageIdForModelType(modelType: ModelType): MessageId? =
        if (mode != Mode.COUNCIL) {
            defaultAssistantMessageId
        } else {
            assistantMessageIds[modelType]
        }

    private suspend fun getOrCreateAccumulator(modelType: ModelType): MessageAccumulator {
        val messageId =
            messageIdForModelType(modelType)
                ?: chatRepository
                    .createAssistantMessage(
                        chatId = chatId,
                        userMessageId = userMessageId,
                        modelType = modelType,
                        pipelineStep = getPipelineStepForModelType(modelType),
                    ).also { newId ->
                        assistantMessageIds[modelType] = newId
                    }

        return _messages.getOrPut(messageId) {
            MessageAccumulator(
                messageId = messageId,
                modelType = modelType,
                pipelineStep = getPipelineStepForModelType(modelType),
                clock = clock,
            )
        }
    }
}

/** Appends one consumed steer segment to [messageId]'s accumulator (ENC-1210). No accumulator, no-op. */
internal fun ChatGenerationAccumulatorManager.appendUserSteer(
    messageId: MessageId,
    verbatim: String,
) {
    messages[messageId]?.appendUserSteer(verbatim)
}

/** Removes one consumed steer segment by ordinal from [messageId]'s accumulator (ENC-1232 rollback). No accumulator, no-op. */
internal fun ChatGenerationAccumulatorManager.removeUserSteer(
    messageId: MessageId,
    ordinal: Int,
    verbatim: String,
) {
    messages[messageId]?.removeUserSteer(ordinal, verbatim)
}

/** Processing only advances the state when not thinking and not already generating content. */
internal fun applyProcessing(accumulator: MessageAccumulator) {
    when (accumulator.currentState) {
        MessageState.THINKING -> Unit
        MessageState.GENERATING -> {
            if (accumulator.content.isEmpty() && accumulator.thinkingRaw.isEmpty()) {
                accumulator.currentState = MessageState.PROCESSING
            }
        }
        else -> accumulator.currentState = MessageState.PROCESSING
    }
}

internal fun defaultModelTypeForMode(mode: Mode): ModelType =
    if (mode == Mode.COUNCIL) ModelType.DRAFT_ONE else ModelType.DEFAULT

internal fun getPipelineStepForModelType(modelType: ModelType): PipelineStep? =
    when (modelType) {
        ModelType.DRAFT_ONE -> PipelineStep.DRAFT_ONE
        ModelType.DRAFT_TWO -> PipelineStep.DRAFT_TWO
        ModelType.MAIN -> PipelineStep.SYNTHESIS
        ModelType.FINAL_SYNTHESIS -> PipelineStep.FINAL
        else -> null
    }
