package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.application.usecase.chat.MessageAccumulator
import com.browntowndev.enclave.application.usecase.chat.getPipelineStepForModelType
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.chat.persistedFailureKindCode
import com.browntowndev.enclave.domain.model.chat.persistedMessageState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry

/**
 * One [ChatPort.persistAllMessageData] call as data. Built only by
 * [MessagePersistenceMapper]. Public because the data-layer persist delegate
 * is the sanctioned consumer that turns a whole-turn batch into one
 * transaction (ENC-1194 slice C).
 */
data class PersistMessageDataRequest(
    val messageId: MessageId,
    val modelType: ModelType,
    val thinkingStartTime: Long,
    val thinkingEndTime: Long,
    val thinkingDuration: Int?,
    val thinkingRaw: String?,
    val content: String,
    val messageState: MessageState,
    val pipelineStep: PipelineStep?,
    val webSearchSources: List<WebSearchSource>,
    val artifacts: List<ArtifactGenerationRequest>,
    val generatedMediaUris: List<String>,
    val generatedMediaAssetIds: List<String>,
    val generatedMediaTypes: List<String>,
    val generatedMediaPrompts: List<String>,
    val transcriptSegments: List<MessageTranscriptSegment>,
    val telemetry: List<TurnTelemetry>,
    /** Stable failure-kind code for a FAILED row (slice G); null otherwise. */
    val failureKind: String? = null,
)

/**
 * The one owner of persisted-content bounding (trim and length cap; tool
 * markup stripping retired in ENC-1197 — calls are captured as segments
 * at the loop boundary) and of the persist field
 * mapping. Public because the data-layer persist delegate maps whole-turn
 * batches through it (ENC-1194 slice C).
 */
object MessagePersistenceMapper {
    fun fromSnapshot(snapshot: MessageSnapshot): PersistMessageDataRequest =
        request(
            messageId = snapshot.messageId,
            modelType = snapshot.modelType,
            thinkingStartTime = snapshot.thinkingStartTime,
            thinkingEndTime = snapshot.thinkingEndTime,
            thinkingDuration = snapshot.thinkingDurationSeconds.toInt(),
            thinkingRaw = snapshot.thinkingRaw.ifBlank { null },
            content = sanitizePersistedContent(snapshot.content),
            messageState = snapshot.persistedMessageState(),
            pipelineStep = snapshot.pipelineStep,
            webSearchSources = snapshot.webSearchSources,
            artifacts = snapshot.artifacts,
            generatedMediaUris = snapshot.generatedMediaUris,
            generatedMediaAssetIds = snapshot.generatedMediaAssetIds,
            generatedMediaTypes = snapshot.generatedMediaTypes,
            generatedMediaPrompts = snapshot.generatedMediaPrompts,
            transcriptSegments = snapshot.transcriptSegments,
            telemetry = snapshot.telemetryRows,
            failureKind = snapshot.persistedFailureKind(),
        )

    internal fun fromAccumulator(accumulator: MessageAccumulator): PersistMessageDataRequest {
        // Same persist-point derivation as the snapshot path (slice G): a
        // failed/blocked accumulator carries isComplete + failureKind with
        // currentState COMPLETE; it must persist FAILED + kind, never a
        // success masquerade (handoff-terminal path).
        val persistedState =
            if (accumulator.isComplete && accumulator.failureKind != null) {
                MessageState.FAILED
            } else {
                accumulator.currentState
            }
        return request(
            messageId = accumulator.messageId,
            modelType = accumulator.modelType,
            thinkingStartTime = accumulator.thinkingStartTime ?: 0L,
            thinkingEndTime = accumulator.thinkingEndTime ?: 0L,
            thinkingDuration = accumulator.thinkingDurationSeconds.toInt(),
            thinkingRaw = accumulator.thinkingRaw.toString().ifBlank { null },
            content = sanitizePersistedContent(accumulator.content.toString()),
            messageState = persistedState,
            pipelineStep = getPipelineStepForModelType(accumulator.modelType),
            webSearchSources = accumulator.webSearchSources.toList(),
            artifacts = accumulator.artifacts.toList(),
            generatedMediaUris = accumulator.generatedMediaUris.toList(),
            generatedMediaAssetIds = accumulator.generatedMediaAssetIds.toList(),
            generatedMediaTypes = accumulator.generatedMediaTypes.toList(),
            generatedMediaPrompts = accumulator.generatedMediaPrompts.toList(),
            transcriptSegments = accumulator.toTranscriptSegments(),
            telemetry = accumulator.telemetryRows.toList(),
            failureKind =
                if (persistedState == MessageState.FAILED) accumulator.failureKind?.name else null,
        )
    }

    /**
     * The one persist-point derivation (slice G): a terminal snapshot's
     * outcome owns the durable state and failure-kind code. NotSaved never
     * persists as COMPLETE — it stays PROCESSING for the reconciler. A
     * snapshot without a stamped terminal phase keeps its messageState.
     */
    private fun MessageSnapshot.persistedFailureKind(): String? =
        when (val phase = turnPhase) {
            is TurnPhase.Terminal -> phase.outcome.persistedFailureKindCode()
            null -> failureKindCode ?: failureKind?.name
            is TurnPhase.Active -> null
        }

    private fun MessageSnapshot.persistedMessageState(): MessageState =
        when (val phase = turnPhase) {
            is TurnPhase.Terminal -> phase.outcome.persistedMessageState()
            else -> messageState
        }

    @Suppress("LongParameterList")
    private fun request(
        messageId: MessageId,
        modelType: ModelType,
        thinkingStartTime: Long,
        thinkingEndTime: Long,
        thinkingDuration: Int?,
        thinkingRaw: String?,
        content: String,
        messageState: MessageState,
        pipelineStep: PipelineStep?,
        webSearchSources: List<WebSearchSource>,
        artifacts: List<ArtifactGenerationRequest>,
        generatedMediaUris: List<String>,
        generatedMediaAssetIds: List<String>,
        generatedMediaTypes: List<String>,
        generatedMediaPrompts: List<String>,
        transcriptSegments: List<MessageTranscriptSegment>,
        telemetry: List<TurnTelemetry>,
        failureKind: String? = null,
    ): PersistMessageDataRequest =
        PersistMessageDataRequest(
            messageId = messageId,
            modelType = modelType,
            thinkingStartTime = thinkingStartTime,
            thinkingEndTime = thinkingEndTime,
            thinkingDuration = thinkingDuration,
            thinkingRaw = thinkingRaw,
            content = content,
            messageState = messageState,
            pipelineStep = pipelineStep,
            webSearchSources = webSearchSources,
            artifacts = artifacts,
            generatedMediaUris = generatedMediaUris,
            generatedMediaAssetIds = generatedMediaAssetIds,
            generatedMediaTypes = generatedMediaTypes,
            generatedMediaPrompts = generatedMediaPrompts,
            transcriptSegments = transcriptSegments,
            telemetry = telemetry,
            failureKind = failureKind,
        )

    fun sanitizePersistedContent(content: String): String = content.trim().take(MAX_PERSIST_CONTENT_CHARS)

    private const val MAX_PERSIST_CONTENT_CHARS = 100_000
}

internal suspend fun ChatPort.persistMessageData(request: PersistMessageDataRequest) {
    persistAllMessageData(
        messageId = request.messageId,
        modelType = request.modelType,
        thinkingStartTime = request.thinkingStartTime,
        thinkingEndTime = request.thinkingEndTime,
        thinkingDuration = request.thinkingDuration,
        thinkingRaw = request.thinkingRaw,
        content = request.content,
        messageState = request.messageState,
        pipelineStep = request.pipelineStep,
        webSearchSources = request.webSearchSources,
        artifacts = request.artifacts,
        generatedMediaUris = request.generatedMediaUris,
        generatedMediaAssetIds = request.generatedMediaAssetIds,
        generatedMediaTypes = request.generatedMediaTypes,
        generatedMediaPrompts = request.generatedMediaPrompts,
        transcriptSegments = request.transcriptSegments,
        telemetry = request.telemetry,
        failureKind = request.failureKind,
    )
}
