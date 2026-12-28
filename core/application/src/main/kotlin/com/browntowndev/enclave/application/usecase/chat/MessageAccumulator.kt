package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MAX_TOOL_CALL_JSON_CHARS
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.ToolResultSummarizer
import com.browntowndev.enclave.domain.util.ToolResultSummary

// ENC-943 (LargeClass, 384 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-943 (TooManyFunctions, 18 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
// ENC-943 (LongParameterList, 20 params): Cohesive input contract for this single operation; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LargeClass", "TooManyFunctions", "LongParameterList")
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
    private val summarizeToolResult: (
        toolName: String,
        argumentsJson: String,
        resultJson: String,
        softFailure: Boolean,
    ) -> ToolResultSummary = { toolName, argumentsJson, resultJson, softFailure ->
        ToolResultSummarizer.summarize(toolName, argumentsJson, resultJson, softFailure)
    },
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
    private var pendingRetrySegmentBoundary = false
    private var pendingAnswerStreamThinkingBoundary = false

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

    var failureCorrelationId: String? = null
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
                is MessageTranscriptSegment.ToolCalls ->
                    transcriptSegmentsMutable.add(
                        MutableTranscriptSegment(
                            kind = TranscriptSegmentKind.TOOL_CALLS,
                            text = StringBuilder(),
                            toolCalls = seg.calls.toMutableList(),
                        ),
                    )
                is MessageTranscriptSegment.UserSteer ->
                    transcriptSegmentsMutable.add(
                        MutableTranscriptSegment(
                            kind = TranscriptSegmentKind.USER_STEER,
                            text = StringBuilder(seg.verbatim),
                        ),
                    )
            }
        }
        markTranscriptSegmentsDirty()
    }

    fun markAnswerStreamBoundaryIfNeeded() {
        if (transcriptSegmentsMutable.lastOrNull()?.kind == TranscriptSegmentKind.THINKING) {
            sealOpenThinkingSegment()
            pendingAnswerStreamThinkingBoundary = true
            return
        }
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
                (
                    transcriptSegmentsMutable.last().kind == TranscriptSegmentKind.ASSISTANT_TEXT ||
                        transcriptSegmentsMutable.last().kind == TranscriptSegmentKind.TOOL_CALLS ||
                        transcriptSegmentsMutable.last().kind == TranscriptSegmentKind.USER_STEER
                )
        val startsFreshThinkingAfterRetry =
            consumeRetryBoundaryFor(TranscriptSegmentKind.THINKING)
        val startsFreshThinkingAfterAnswerStreamBoundary =
            consumeAnswerStreamThinkingBoundary()
        val startsNewThinkingSegment =
            startsNewThinkingWaveAfterAnswer || startsFreshThinkingAfterRetry ||
                startsFreshThinkingAfterAnswerStreamBoundary
        if (startsNewThinkingSegment) {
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
            startsNewThinkingSegment -> {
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

        val startsFreshAnswerAfterRetry =
            consumeRetryBoundaryFor(TranscriptSegmentKind.ASSISTANT_TEXT)
        val shouldStartNewAnswerSegment = consumeAnswerStreamBoundary() || startsFreshAnswerAfterRetry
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
            transcriptSegmentsMutable.last().kind == TranscriptSegmentKind.TOOL_CALLS ||
                transcriptSegmentsMutable.last().kind == TranscriptSegmentKind.USER_STEER ||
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

    /**
     * Opens a [TranscriptSegmentKind.USER_STEER] segment for one consumed steer
     * (ENC-1210). Always a new segment at the next ordinal: the verbatim text
     * never merges into a neighboring thinking or answer segment, and later
     * deltas open fresh segments after it (see [appendContent]/[appendThinking]).
     * Closes any open Thinking segment first, like a boundary.
     */
    fun appendUserSteer(verbatim: String) {
        if (transcriptSegmentsMutable.lastOrNull()?.kind == TranscriptSegmentKind.THINKING) {
            finalizeOpenThinkingSegment()
        }
        if (thinkingStartTime != null && thinkingEndTime == null) {
            thinkingEndTime = clock.currentTimeMillis()
        }
        transcriptSegmentsMutable.add(
            MutableTranscriptSegment(
                kind = TranscriptSegmentKind.USER_STEER,
                text = StringBuilder(verbatim),
            ),
        )
        markTranscriptSegmentsDirty()
        markScalarDirty()
    }

    /**
     * Removes the USER_STEER segment at [ordinal] (ENC-1232 rollback of a fold whose
     * provider call never completed). The ordinal is the lookup key; [verbatim] guards
     * against removing a different segment. Segment ordinals are index-derived, so
     * later segments renumber on removal. No matching segment, no-op.
     */
    fun removeUserSteer(
        ordinal: Int,
        verbatim: String,
    ) {
        val segment = transcriptSegmentsMutable.getOrNull(ordinal) ?: return
        if (segment.kind != TranscriptSegmentKind.USER_STEER || segment.text.toString() != verbatim) return
        transcriptSegmentsMutable.removeAt(ordinal)
        markTranscriptSegmentsDirty()
        markScalarDirty()
    }

    /**
     * Opens one ToolCalls segment for a whole ExecuteTools batch, in engine order.
     * Closes any open Thinking segment first, like [appendContent]. Adjacent batches
     * always open adjacent segments; batches are never merged.
     */
    fun appendToolCallsStarted(calls: List<AgentToolCall>) {
        if (calls.isEmpty()) return
        pendingRetrySegmentBoundary = false
        pendingAnswerStreamBoundary = false
        if (thinkingStartTime != null && thinkingEndTime == null) {
            thinkingEndTime = clock.currentTimeMillis()
        }
        if (transcriptSegmentsMutable.lastOrNull()?.kind == TranscriptSegmentKind.THINKING) {
            finalizeOpenThinkingSegment()
        }
        val now = clock.currentTimeMillis()
        val records =
            calls.map { call ->
                val overCap = call.argumentsJson.length > MAX_TOOL_CALL_JSON_CHARS
                ToolCallRecord(
                    callId = call.callId,
                    toolName = call.name,
                    status = ToolCallStatus.RUNNING,
                    startedAtMs = now,
                    argumentsJson = if (overCap) call.argumentsJson.take(MAX_TOOL_CALL_JSON_CHARS) else call.argumentsJson,
                    argumentsTruncated = overCap,
                )
            }
        transcriptSegmentsMutable.add(
            MutableTranscriptSegment(
                kind = TranscriptSegmentKind.TOOL_CALLS,
                text = StringBuilder(),
                toolCalls = records.toMutableList(),
            ),
        )
        markTranscriptSegmentsDirty()
        markScalarDirty()
    }

    /**
     * Completes the RUNNING record for [callId] wherever its batch segment sits.
     * A soft failure (or an error result) lands as FAILED with a failure message;
     * the summary and detail are computed from the whole result and kept whole,
     * while the stored result is capped at [MAX_TOOL_CALL_JSON_CHARS].
     * Unknown call ids are ignored.
     */
    fun finishToolCall(
        callId: String,
        toolName: String,
        resultJson: String,
        softFailure: Boolean,
        truncated: Boolean,
        durationMs: Long?,
    ) {
        val segment =
            transcriptSegmentsMutable.lastOrNull { seg ->
                seg.kind == TranscriptSegmentKind.TOOL_CALLS && seg.toolCalls.any { it.callId == callId }
            } ?: return
        val index = segment.toolCalls.indexOfFirst { it.callId == callId }
        if (index < 0) return
        val record = segment.toolCalls[index]
        val summarized =
            try {
                summarizeToolResult(toolName, record.argumentsJson, resultJson, softFailure)
            } catch (_: Throwable) {
                ToolResultSummarizer.generic(toolName, record.argumentsJson)
            }
        val overCap = resultJson.length > MAX_TOOL_CALL_JSON_CHARS
        segment.toolCalls[index] =
            record.copy(
                status = if (softFailure || summarized.failureMessage != null) ToolCallStatus.FAILED else ToolCallStatus.COMPLETED,
                durationMs = durationMs,
                summary = summarized.summary,
                detailJson = summarized.detailJson,
                resultJson = if (overCap) resultJson.take(MAX_TOOL_CALL_JSON_CHARS) else resultJson,
                resultTruncated = truncated || overCap,
                failureMessage = summarized.failureMessage,
            )
        markTranscriptSegmentsDirty()
        markScalarDirty()
    }

    /**
     * Closes the currently open segment for a model API retry without
     * discarding emitted content. The retried attempt starts a fresh
     * segment on its first delta; already-emitted segments stay in order.
     */
    /**
     * Terminalizes every still-RUNNING record so a turn that ends mid-batch
     * (failure, block, finish, or retry) never persists calls as running forever.
     */
    fun finalizeRunningToolCalls(status: ToolCallStatus = ToolCallStatus.INTERRUPTED) {
        var changed = false
        val now = clock.currentTimeMillis()
        transcriptSegmentsMutable.forEach { segment ->
            if (segment.kind == TranscriptSegmentKind.TOOL_CALLS) {
                segment.toolCalls =
                    segment.toolCalls
                        .map { record ->
                            if (record.status == ToolCallStatus.RUNNING) {
                                changed = true
                                record.copy(
                                    status = status,
                                    durationMs =
                                        record.durationMs
                                            ?: record.startedAtMs?.let { (now - it).coerceAtLeast(0L) },
                                    failureMessage = record.failureMessage ?: "Tool call did not finish",
                                )
                            } else {
                                record
                            }
                        }.toMutableList()
            }
        }
        if (changed) {
            markTranscriptSegmentsDirty()
            markScalarDirty()
        }
    }

    /**
     * Terminal snapshot production never persists RUNNING records: a
     * COMPLETE (or completed) accumulator finalizes stranded calls here, so
     * every path building persisted segments from a terminal accumulator is
     * safe. TurnSession settles that never reach COMPLETE on the accumulator
     * are finalized there instead, keyed to the settled outcome.
     */
    private fun finalizeRunningToolCallsIfTerminal() {
        if (currentState.isTerminal || isComplete) {
            val status =
                if (failureKind == ChatInferenceFailureKind.TOOL_BLOCKED) {
                    ToolCallStatus.CANCELLED
                } else {
                    ToolCallStatus.INTERRUPTED
                }
            finalizeRunningToolCalls(status)
        }
    }

    fun closeOpenSegmentForRetry() {
        finalizeRunningToolCalls()
        sealOpenThinkingSegment()
        if (transcriptSegmentsMutable.isNotEmpty()) {
            pendingRetrySegmentBoundary = true
        }
        pendingAnswerStreamBoundary = false
        currentState = MessageState.PROCESSING
    }

    private fun consumeRetryBoundaryFor(kind: TranscriptSegmentKind): Boolean {
        if (!pendingRetrySegmentBoundary) return false
        pendingRetrySegmentBoundary = false
        return transcriptSegmentsMutable.lastOrNull()?.kind == kind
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

    private fun consumeAnswerStreamThinkingBoundary(): Boolean {
        if (!pendingAnswerStreamThinkingBoundary) return false
        pendingAnswerStreamThinkingBoundary = false
        return transcriptSegmentsMutable.lastOrNull()?.kind == TranscriptSegmentKind.THINKING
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

    private fun sealOpenThinkingSegment() {
        finalizeOpenThinkingSegmentIfAny()
        if (thinkingStartTime != null && thinkingEndTime == null) {
            thinkingEndTime = clock.currentTimeMillis()
        }
    }

    fun toTranscriptSegments(finalizeOpenThinking: Boolean = true): List<MessageTranscriptSegment> {
        finalizeRunningToolCallsIfTerminal()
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
                TranscriptSegmentKind.TOOL_CALLS ->
                    MessageTranscriptSegment.ToolCalls(
                        ordinal = index,
                        calls = seg.toolCalls.toList(),
                    )
                TranscriptSegmentKind.USER_STEER ->
                    MessageTranscriptSegment.UserSteer(
                        ordinal = index,
                        verbatim = seg.text.toString(),
                    )
            }
        }

    fun toSnapshot(): MessageSnapshot {
        val shouldFinalizeOpenThinking = currentState != MessageState.THINKING
        if (shouldFinalizeOpenThinking) {
            finalizeOpenThinkingSegmentIfAny()
        }
        finalizeRunningToolCallsIfTerminal()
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
            failureCorrelationId = failureCorrelationId,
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
    TOOL_CALLS,
    USER_STEER,
}

internal data class MutableTranscriptSegment(
    val kind: TranscriptSegmentKind,
    val text: StringBuilder,
    var thinkingStartMs: Long? = null,
    var thinkingEndMs: Long? = null,
    /** From DB restore when wall-clock bounds are missing but denormalized seconds were stored. */
    var restoredDurationSeconds: Long? = null,
    var toolCalls: MutableList<ToolCallRecord> = mutableListOf(),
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
