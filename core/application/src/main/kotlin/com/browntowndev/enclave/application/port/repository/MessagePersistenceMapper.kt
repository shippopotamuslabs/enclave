package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.application.usecase.chat.MessageAccumulator
import com.browntowndev.enclave.application.usecase.chat.getPipelineStepForModelType
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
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
)

/**
 * The one owner of persisted-content sanitization and of the persist field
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
            messageState = snapshot.messageState,
            pipelineStep = snapshot.pipelineStep,
            webSearchSources = snapshot.webSearchSources,
            artifacts = snapshot.artifacts,
            generatedMediaUris = snapshot.generatedMediaUris,
            generatedMediaAssetIds = snapshot.generatedMediaAssetIds,
            generatedMediaTypes = snapshot.generatedMediaTypes,
            generatedMediaPrompts = snapshot.generatedMediaPrompts,
            transcriptSegments = snapshot.transcriptSegments,
            telemetry = snapshot.telemetryRows,
        )

    internal fun fromAccumulator(accumulator: MessageAccumulator): PersistMessageDataRequest =
        request(
            messageId = accumulator.messageId,
            modelType = accumulator.modelType,
            thinkingStartTime = accumulator.thinkingStartTime ?: 0L,
            thinkingEndTime = accumulator.thinkingEndTime ?: 0L,
            thinkingDuration = accumulator.thinkingDurationSeconds.toInt(),
            thinkingRaw = accumulator.thinkingRaw.toString().ifBlank { null },
            content = sanitizePersistedContent(accumulator.content.toString()),
            messageState = accumulator.currentState,
            pipelineStep = getPipelineStepForModelType(accumulator.modelType),
            webSearchSources = accumulator.webSearchSources.toList(),
            artifacts = accumulator.artifacts.toList(),
            generatedMediaUris = accumulator.generatedMediaUris.toList(),
            generatedMediaAssetIds = accumulator.generatedMediaAssetIds.toList(),
            generatedMediaTypes = accumulator.generatedMediaTypes.toList(),
            generatedMediaPrompts = accumulator.generatedMediaPrompts.toList(),
            transcriptSegments = accumulator.toTranscriptSegments(),
            telemetry = accumulator.telemetryRows.toList(),
        )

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
        )

    fun sanitizePersistedContent(content: String): String {
        val withoutToolCalls = TOOL_CALL_TRACE_REGEX.replace(content, "")
        return TOOL_RESULT_TRACE_REGEX.replace(withoutToolCalls, "").trim().take(MAX_PERSIST_CONTENT_CHARS)
    }

    private const val MAX_PERSIST_CONTENT_CHARS = 100_000

    @Suppress("MaxLineLength")
    private val TOOL_CALL_TRACE_REGEX =
        Regex(
            """(?s)<tool_call\b[^>]*>.*?</tool_call>|<!\[CDATA\[<tool>\s*\{.*?\}\s*</tool>\]\]>|autocomplete\s*\{.*?\}\s*autocomplete|,?\{"name"\s*:\s*"[^"]+"\s*,\s*"arguments"\s*:\s*\{[^}]*\}\s*\}\s*,?""",
        )
    private val TOOL_RESULT_TRACE_REGEX = Regex("(?s)<tool_result>.*?</tool_result>")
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
    )
}
