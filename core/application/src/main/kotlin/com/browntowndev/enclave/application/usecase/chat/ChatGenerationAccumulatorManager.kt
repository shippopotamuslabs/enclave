package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.mergeArtifactGenerationRequests
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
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

    suspend fun reduce(state: MessageGenerationState): AccumulatedMessages {
        when (state) {
            is MessageGenerationState.CompletedButNotSaved -> onCompletedButNotSaved(state)

            is MessageGenerationState.EngineLoading,
            is MessageGenerationState.Processing,
            is MessageGenerationState.ThinkingLive,
            is MessageGenerationState.AnswerStreamBoundary,
            is MessageGenerationState.GeneratingText,
            is MessageGenerationState.WebSearchSourcesAttached,
            -> reduceStreamState(state)

            else -> reduceCompletionState(state)
        }

        return toMessagesState()
    }

    /** Stream-accumulation states (engine loading through attached sources). */
    private suspend fun reduceStreamState(state: MessageGenerationState) {
        when (state) {
            is MessageGenerationState.EngineLoading -> onEngineLoading(state)
            is MessageGenerationState.Processing -> onProcessing(state)
            is MessageGenerationState.ThinkingLive -> onThinkingLive(state)
            is MessageGenerationState.AnswerStreamBoundary -> onAnswerStreamBoundary(state)
            is MessageGenerationState.GeneratingText -> onGeneratingText(state)
            is MessageGenerationState.WebSearchSourcesAttached -> onWebSearchSourcesAttached(state)
            else -> Unit
        }
    }

    /** Attached-content and terminal states (artifacts through failure). */
    private suspend fun reduceCompletionState(state: MessageGenerationState) {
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

    private suspend fun onEngineLoading(state: MessageGenerationState.EngineLoading) {
        getOrCreateAccumulator(state.modelType).currentState = MessageState.ENGINE_LOADING
    }

    private suspend fun onProcessing(state: MessageGenerationState.Processing) {
        applyProcessing(getOrCreateAccumulator(state.modelType))
    }

    private suspend fun onThinkingLive(state: MessageGenerationState.ThinkingLive) {
        getOrCreateAccumulator(state.modelType).apply {
            appendThinking(state.thinkingChunk)
            currentState = MessageState.THINKING
        }
    }

    private suspend fun onAnswerStreamBoundary(state: MessageGenerationState.AnswerStreamBoundary) {
        getOrCreateAccumulator(state.modelType).markAnswerStreamBoundaryIfNeeded()
    }

    private suspend fun onGeneratingText(state: MessageGenerationState.GeneratingText) {
        getOrCreateAccumulator(state.modelType).apply {
            appendContent(state.textDelta)
            currentState = MessageState.GENERATING
        }
    }

    private suspend fun onWebSearchSourcesAttached(state: MessageGenerationState.WebSearchSourcesAttached) {
        getOrCreateAccumulator(state.modelType).apply {
            webSearchSources.addAll(state.sources)
        }
    }

    private suspend fun onArtifactsAttached(state: MessageGenerationState.ArtifactsAttached) {
        getOrCreateAccumulator(state.modelType).apply {
            val merged = mergeArtifactGenerationRequests(artifacts.toList(), state.artifacts)
            artifacts.clear()
            artifacts.addAll(merged)
        }
    }

    private suspend fun onMediaAttached(state: MessageGenerationState.MediaAttached) {
        addMediaIfAbsent(
            accumulator = getOrCreateAccumulator(state.modelType),
            mediaUris = state.mediaUris,
            mediaIds = state.mediaIds,
            mediaTypes = state.mediaTypes,
            prompts = state.prompts,
        )
    }

    private suspend fun onTelemetryCaptured(state: MessageGenerationState.TelemetryCaptured) {
        getOrCreateAccumulator(state.modelType).addTelemetry(state.telemetry)
    }

    private suspend fun onModelApiRetryScheduled(state: MessageGenerationState.ModelApiRetryScheduled) {
        getOrCreateAccumulator(state.modelType).clearStreamingContent()
    }

    /** Step completion and finish both mark the accumulator complete. */
    private suspend fun onStepOrFinished(state: MessageGenerationState) {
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

    private suspend fun onBlocked(state: MessageGenerationState.Blocked) {
        getOrCreateAccumulator(state.modelType).apply {
            replaceContent("[Blocked: ${state.reason}]")
            isComplete = true
            currentState = MessageState.COMPLETE
        }
    }

    private suspend fun onFailed(state: MessageGenerationState.Failed) {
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

    private suspend fun onCompletedButNotSaved(state: MessageGenerationState.CompletedButNotSaved) {
        // Persistence failed for the whole turn, so every accumulated
        // message is flagged not-saved while keeping its generated content.
        if (_messages.isEmpty()) {
            getOrCreateAccumulator(state.modelType)
        }
        flagCompletedButNotSaved()
    }

    /**
     * Adds media uris not already present, aligning ids/types/prompts by index when
     * supplied (order is assumed preserved between uris, ids, types, prompts).
     */
    private fun addMediaIfAbsent(
        accumulator: MessageAccumulator,
        mediaUris: List<String>,
        mediaIds: List<String>,
        mediaTypes: List<String>,
        prompts: List<String>,
    ) {
        mediaUris.forEachIndexed { index, newUri ->
            if (accumulator.generatedMediaUris.none { it == newUri }) {
                accumulator.generatedMediaUris.add(newUri)
                if (index < mediaIds.size) accumulator.generatedMediaAssetIds.add(mediaIds[index])
                if (index < mediaTypes.size) accumulator.generatedMediaTypes.add(mediaTypes[index])
                if (index < prompts.size) accumulator.generatedMediaPrompts.add(prompts[index])
            }
        }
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
                failureKind = snapshot.failureKind
                failureProviderDetail = snapshot.failureProviderDetail
                completedButNotSaved = snapshot.completedButNotSaved
            }
        }

    /** Merges snapshot artifacts (port-attached placeholders upgrade when inference emits the full doc). */
    private fun syncSnapshotArtifacts(
        accumulator: MessageAccumulator,
        snapshot: MessageSnapshot,
    ) {
        val mergedArtifacts =
            mergeArtifactGenerationRequests(accumulator.artifacts.toList(), snapshot.artifacts)
        accumulator.artifacts.clear()
        accumulator.artifacts.addAll(mergedArtifacts)
    }

    /** Adds snapshot web search sources whose URLs are not already present. */
    private fun syncSnapshotSources(
        accumulator: MessageAccumulator,
        snapshot: MessageSnapshot,
    ) {
        snapshot.webSearchSources.forEach { snapshotSource ->
            if (accumulator.webSearchSources.none { it.url == snapshotSource.url }) {
                accumulator.webSearchSources.add(snapshotSource)
            }
        }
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
            getOrCreateAccumulator(defaultModelTypeForMode())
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

    private fun defaultModelTypeForMode(): ModelType =
        when (mode) {
            Mode.FAST -> ModelType.FAST
            Mode.THINKING -> ModelType.THINKING
            Mode.COUNCIL -> ModelType.DRAFT_ONE
            Mode.OTHER -> ModelType.FAST
        }

    suspend fun markIncompleteAsCancelled() {
        if (_messages.isEmpty()) {
            getOrCreateAccumulator(defaultModelTypeForMode())
        }

        _messages.values.filter { !it.isComplete }.forEach { accumulator ->
            accumulator.isComplete = true
            accumulator.currentState = MessageState.COMPLETE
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

    private suspend fun getOrCreateAccumulator(modelType: ModelType): MessageAccumulator {
        val messageId =
            if (mode != Mode.COUNCIL) {
                defaultAssistantMessageId
            } else {
                assistantMessageIds[modelType]
                    ?: chatRepository
                        .createAssistantMessage(
                            chatId = chatId,
                            userMessageId = userMessageId,
                            modelType = modelType,
                            pipelineStep = getPipelineStepForModelType(modelType),
                        ).also { newId ->
                            assistantMessageIds[modelType] = newId
                        }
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

/** Processing only advances the state when not thinking and not already generating content. */
private fun applyProcessing(accumulator: MessageAccumulator) {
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

@Suppress("LongParameterList")
internal class MessageAccumulator(
    val messageId: MessageId,
    val modelType: ModelType,
    val content: StringBuilder = StringBuilder(),
    val thinkingRaw: StringBuilder = StringBuilder(),
    thinkingStartTime: Long? = null,
    thinkingEndTime: Long? = null,
    isComplete: Boolean = false,
    currentState: MessageState = MessageState.PROCESSING,
    pipelineStep: PipelineStep? = null,
    failureErrorCategory: ChatInferenceErrorCategory? = null,
    completedButNotSaved: Boolean = false,
    webSearchSources: MutableList<WebSearchSource> = mutableListOf(),
    artifacts: MutableList<ArtifactGenerationRequest> = mutableListOf(),
    generatedMediaUris: MutableList<String> = mutableListOf(),
    generatedMediaAssetIds: MutableList<String> = mutableListOf(),
    generatedMediaTypes: MutableList<String> = mutableListOf(),
    generatedMediaPrompts: MutableList<String> = mutableListOf(),
    val telemetryRows: MutableList<TurnTelemetry> = mutableListOf(),
    private val transcriptSegmentsMutable: MutableList<MutableTranscriptSegment> = mutableListOf(),
    private val clock: Clock,
) {
    private val webSearchSourcesList = SnapshotMutableList(webSearchSources)
    private val artifactsList = SnapshotMutableList(artifacts)
    private val generatedMediaUrisList = SnapshotMutableList(generatedMediaUris)
    private val generatedMediaAssetIdsList = SnapshotMutableList(generatedMediaAssetIds)
    private val generatedMediaTypesList = SnapshotMutableList(generatedMediaTypes)
    private val generatedMediaPromptsList = SnapshotMutableList(generatedMediaPrompts)
    private val webSearchSourcesSnapshot = CachedListSnapshot(webSearchSourcesList)
    private val artifactsSnapshot = CachedListSnapshot(artifactsList)
    private val generatedMediaUrisSnapshot = CachedListSnapshot(generatedMediaUrisList)
    private val generatedMediaAssetIdsSnapshot = CachedListSnapshot(generatedMediaAssetIdsList)
    private val generatedMediaTypesSnapshot = CachedListSnapshot(generatedMediaTypesList)
    private val generatedMediaPromptsSnapshot = CachedListSnapshot(generatedMediaPromptsList)
    private var transcriptSegmentsVersion = 0
    private var cachedTranscriptSegmentsVersion = -1
    private var cachedTranscriptSegments: List<MessageTranscriptSegment> = emptyList()
    private var scalarVersion = 0
    private var telemetryRowsVersion = 0
    private var cachedSnapshotVersion = -1L
    private var cachedSnapshot: MessageSnapshot? = null
    private var pendingAnswerStreamBoundary = false

    val webSearchSources: MutableList<WebSearchSource> = webSearchSourcesList
    val artifacts: MutableList<ArtifactGenerationRequest> = artifactsList
    val generatedMediaUris: MutableList<String> = generatedMediaUrisList
    val generatedMediaAssetIds: MutableList<String> = generatedMediaAssetIdsList
    val generatedMediaTypes: MutableList<String> = generatedMediaTypesList
    val generatedMediaPrompts: MutableList<String> = generatedMediaPromptsList

    var thinkingStartTime: Long? = thinkingStartTime
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var thinkingEndTime: Long? = thinkingEndTime
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var isComplete: Boolean = isComplete
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var currentState: MessageState = currentState
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var pipelineStep: PipelineStep? = pipelineStep
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var failureErrorCategory: ChatInferenceErrorCategory? = failureErrorCategory
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var failureKind: ChatInferenceFailureKind? = null
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var failureProviderDetail: String? = null
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    var completedButNotSaved: Boolean = completedButNotSaved
        set(value) {
            if (field != value) {
                field = value
                markScalarDirty()
            }
        }

    val thinkingDurationSeconds: Long
        get() {
            val start = thinkingStartTime
            val end = thinkingEndTime
            return if (start != null && end != null) {
                (end - start) / 1000
            } else {
                0
            }
        }

    fun restoreTranscriptSegments(segments: List<MessageTranscriptSegment>) {
        transcriptSegmentsMutable.clear()
        segments.forEach { seg ->
            when (seg) {
                is MessageTranscriptSegment.Thinking ->
                    transcriptSegmentsMutable.add(
                        MutableTranscriptSegment(
                            kind = TranscriptSegmentKind.THINKING,
                            text = StringBuilder(seg.text),
                            thinkingStartMs = seg.thinkingStartTime,
                            thinkingEndMs = seg.thinkingEndTime,
                            restoredDurationSeconds = seg.thinkingDurationSeconds?.takeIf { it > 0L },
                        ),
                    )
                is MessageTranscriptSegment.AssistantText ->
                    transcriptSegmentsMutable.add(
                        MutableTranscriptSegment(
                            kind = TranscriptSegmentKind.ASSISTANT_TEXT,
                            text = StringBuilder(seg.text),
                        ),
                    )
            }
        }
        markTranscriptSegmentsDirty()
    }

    fun markAnswerStreamBoundaryIfNeeded() {
        if (hasNonEmptyAssistantText()) {
            pendingAnswerStreamBoundary = true
        }
    }

    fun appendThinking(chunk: String) {
        if (thinkingEndTime != null) {
            thinkingEndTime = null
            thinkingStartTime = clock.currentTimeMillis()
        } else if (thinkingStartTime == null) {
            thinkingStartTime = clock.currentTimeMillis()
        }

        val startsNewThinkingWaveAfterAnswer =
            transcriptSegmentsMutable.isNotEmpty() &&
                transcriptSegmentsMutable.last().kind == TranscriptSegmentKind.ASSISTANT_TEXT
        if (startsNewThinkingWaveAfterAnswer) {
            pendingAnswerStreamBoundary = false
            thinkingRaw.appendSegmentSeparatorIfNeeded()
        }
        thinkingRaw.append(chunk)

        val now = clock.currentTimeMillis()
        when {
            transcriptSegmentsMutable.isEmpty() -> {
                transcriptSegmentsMutable.add(
                    MutableTranscriptSegment(
                        kind = TranscriptSegmentKind.THINKING,
                        text = StringBuilder(chunk),
                        thinkingStartMs = now,
                    ),
                )
            }
            startsNewThinkingWaveAfterAnswer -> {
                transcriptSegmentsMutable.add(
                    MutableTranscriptSegment(
                        kind = TranscriptSegmentKind.THINKING,
                        text = StringBuilder(chunk),
                        thinkingStartMs = now,
                    ),
                )
            }
            else -> transcriptSegmentsMutable.last().text.append(chunk)
        }
        markTranscriptSegmentsDirty()
        markScalarDirty()
    }

    fun appendContent(chunk: String) {
        if (chunk.isEmpty()) return

        val shouldStartNewAnswerSegment = consumeAnswerStreamBoundary()
        if (shouldStartNewAnswerSegment) {
            content.appendSegmentSeparatorIfNeeded()
        }
        content.append(chunk)
        if (thinkingStartTime != null && thinkingEndTime == null) {
            thinkingEndTime = clock.currentTimeMillis()
        }

        when {
            transcriptSegmentsMutable.isEmpty() -> {
                transcriptSegmentsMutable.add(
                    MutableTranscriptSegment(
                        kind = TranscriptSegmentKind.ASSISTANT_TEXT,
                        text = StringBuilder(chunk),
                    ),
                )
            }
            transcriptSegmentsMutable.last().kind == TranscriptSegmentKind.THINKING -> {
                finalizeOpenThinkingSegment()
                transcriptSegmentsMutable.add(
                    MutableTranscriptSegment(
                        kind = TranscriptSegmentKind.ASSISTANT_TEXT,
                        text = StringBuilder(chunk),
                    ),
                )
            }
            shouldStartNewAnswerSegment -> {
                transcriptSegmentsMutable.add(
                    MutableTranscriptSegment(
                        kind = TranscriptSegmentKind.ASSISTANT_TEXT,
                        text = StringBuilder(chunk),
                    ),
                )
            }
            else -> transcriptSegmentsMutable.last().text.append(chunk)
        }
        markTranscriptSegmentsDirty()
        markScalarDirty()
    }

    fun replaceContent(value: String) {
        content.clear()
        content.append(value)
        markScalarDirty()
    }

    fun clearStreamingContent() {
        content.clear()
        thinkingRaw.clear()
        thinkingStartTime = null
        thinkingEndTime = null
        transcriptSegmentsMutable.clear()
        telemetryRows.clear()
        pendingAnswerStreamBoundary = false
        currentState = MessageState.PROCESSING
        markTranscriptSegmentsDirty()
        markScalarDirty()
        telemetryRowsVersion += 1
    }

    private fun hasNonEmptyAssistantText(): Boolean {
        if (content.isNotBlank()) return true
        val last = transcriptSegmentsMutable.lastOrNull() ?: return false
        return last.kind == TranscriptSegmentKind.ASSISTANT_TEXT && last.text.isNotBlank()
    }

    private fun consumeAnswerStreamBoundary(): Boolean {
        if (!pendingAnswerStreamBoundary) return false
        pendingAnswerStreamBoundary = false
        return true
    }

    fun addTelemetry(row: TurnTelemetry) {
        telemetryRows.add(row)
        telemetryRowsVersion += 1
    }

    fun addTelemetryIfAbsent(row: TurnTelemetry) {
        if (telemetryRows.none { it.id == row.id }) {
            telemetryRows.add(row)
            telemetryRowsVersion += 1
        }
    }

    private fun finalizeOpenThinkingSegment(now: Long = clock.currentTimeMillis()) {
        val last = transcriptSegmentsMutable.lastOrNull() ?: return
        if (last.kind == TranscriptSegmentKind.THINKING && last.thinkingEndMs == null && last.thinkingStartMs != null) {
            last.thinkingEndMs = now
            markTranscriptSegmentsDirty()
        }
    }

    private fun finalizeOpenThinkingSegmentIfAny() {
        val last = transcriptSegmentsMutable.lastOrNull() ?: return
        if (last.kind == TranscriptSegmentKind.THINKING && last.thinkingEndMs == null && last.thinkingStartMs != null) {
            last.thinkingEndMs = clock.currentTimeMillis()
            markTranscriptSegmentsDirty()
        }
    }

    fun toTranscriptSegments(finalizeOpenThinking: Boolean = true): List<MessageTranscriptSegment> {
        if (finalizeOpenThinking) {
            finalizeOpenThinkingSegmentIfAny()
        }
        if (cachedTranscriptSegmentsVersion == transcriptSegmentsVersion) {
            return cachedTranscriptSegments
        }
        cachedTranscriptSegments = buildTranscriptSegments()
        cachedTranscriptSegmentsVersion = transcriptSegmentsVersion
        return cachedTranscriptSegments
    }

    private fun buildTranscriptSegments(): List<MessageTranscriptSegment> =
        transcriptSegmentsMutable.mapIndexed { index, seg ->
            when (seg.kind) {
                TranscriptSegmentKind.THINKING -> {
                    val thinkingStartMs = seg.thinkingStartMs
                    val thinkingEndMs = seg.thinkingEndMs
                    val durFromWallClock =
                        if (thinkingStartMs != null && thinkingEndMs != null) {
                            val ms = thinkingEndMs - thinkingStartMs
                            when {
                                ms <= 0L -> null
                                ms < 1000L -> 1L
                                else -> ms / 1000
                            }
                        } else {
                            null
                        }
                    val dur = durFromWallClock ?: seg.restoredDurationSeconds
                    MessageTranscriptSegment.Thinking(
                        ordinal = index,
                        text = seg.text.toString(),
                        thinkingDurationSeconds = dur,
                        thinkingStartTime = seg.thinkingStartMs,
                        thinkingEndTime = seg.thinkingEndMs,
                    )
                }
                TranscriptSegmentKind.ASSISTANT_TEXT ->
                    MessageTranscriptSegment.AssistantText(
                        ordinal = index,
                        text = seg.text.toString(),
                    )
            }
        }

    fun toSnapshot(): MessageSnapshot {
        val shouldFinalizeOpenThinking = currentState != MessageState.THINKING
        if (shouldFinalizeOpenThinking) {
            finalizeOpenThinkingSegmentIfAny()
        }
        val snapshotVersion = snapshotVersion()
        val existingSnapshot = cachedSnapshot
        if (existingSnapshot != null && cachedSnapshotVersion == snapshotVersion) {
            return existingSnapshot
        }

        return MessageSnapshot(
            messageId = messageId,
            modelType = modelType,
            content = content.toString(),
            thinkingRaw = thinkingRaw.toString(),
            thinkingDurationSeconds = thinkingDurationSeconds,
            thinkingStartTime = thinkingStartTime ?: 0L,
            thinkingEndTime = thinkingEndTime ?: 0L,
            isComplete = isComplete,
            messageState = currentState,
            pipelineStep = pipelineStep,
            webSearchSources = webSearchSourcesSnapshot.value(),
            artifacts = artifactsSnapshot.value(),
            generatedMediaUris = generatedMediaUrisSnapshot.value(),
            generatedMediaAssetIds = generatedMediaAssetIdsSnapshot.value(),
            generatedMediaTypes = generatedMediaTypesSnapshot.value(),
            generatedMediaPrompts = generatedMediaPromptsSnapshot.value(),
            transcriptSegments = toTranscriptSegments(finalizeOpenThinking = shouldFinalizeOpenThinking),
            telemetryRows = telemetryRows.toList(),
            failureErrorCategory = failureErrorCategory,
            failureKind = failureKind,
            failureProviderDetail = failureProviderDetail,
            completedButNotSaved = completedButNotSaved,
        ).also { snapshot ->
            cachedSnapshot = snapshot
            cachedSnapshotVersion = snapshotVersion
        }
    }

    private fun markTranscriptSegmentsDirty() {
        transcriptSegmentsVersion += 1
    }

    private fun markScalarDirty() {
        scalarVersion += 1
    }

    private fun snapshotVersion(): Long =
        scalarVersion.toLong() +
            webSearchSourcesList.version +
            artifactsList.version +
            generatedMediaUrisList.version +
            generatedMediaAssetIdsList.version +
            generatedMediaTypesList.version +
            generatedMediaPromptsList.version +
            transcriptSegmentsVersion +
            telemetryRowsVersion
}

internal enum class TranscriptSegmentKind {
    THINKING,
    ASSISTANT_TEXT,
}

internal data class MutableTranscriptSegment(
    val kind: TranscriptSegmentKind,
    val text: StringBuilder,
    var thinkingStartMs: Long? = null,
    var thinkingEndMs: Long? = null,
    /** From DB restore when wall-clock bounds are missing but denormalized seconds were stored. */
    var restoredDurationSeconds: Long? = null,
)

private class SnapshotMutableList<T>(
    initialValues: Collection<T>,
) : AbstractMutableList<T>() {
    private val values = initialValues.toMutableList()

    var version: Int = 0
        private set

    override val size: Int
        get() = values.size

    override fun get(index: Int): T = values[index]

    override fun add(
        index: Int,
        element: T,
    ) {
        values.add(index, element)
        version += 1
    }

    override fun removeAt(index: Int): T {
        val removed = values.removeAt(index)
        version += 1
        return removed
    }

    override fun set(
        index: Int,
        element: T,
    ): T {
        val previous = values.set(index, element)
        version += 1
        return previous
    }

    override fun clear() {
        if (values.isNotEmpty()) {
            values.clear()
            version += 1
        }
    }
}

private class CachedListSnapshot<T>(
    private val source: SnapshotMutableList<T>,
) {
    private var cachedVersion = -1
    private var cachedValue: List<T> = emptyList()

    fun value(): List<T> {
        if (cachedVersion != source.version) {
            cachedValue = source.toList()
            cachedVersion = source.version
        }
        return cachedValue
    }
}

internal fun getPipelineStepForModelType(modelType: ModelType): PipelineStep =
    when (modelType) {
        ModelType.DRAFT_ONE -> PipelineStep.DRAFT_ONE
        ModelType.DRAFT_TWO -> PipelineStep.DRAFT_TWO
        ModelType.MAIN -> PipelineStep.SYNTHESIS
        ModelType.FINAL_SYNTHESIS -> PipelineStep.FINAL
        else -> PipelineStep.FINAL
    }
