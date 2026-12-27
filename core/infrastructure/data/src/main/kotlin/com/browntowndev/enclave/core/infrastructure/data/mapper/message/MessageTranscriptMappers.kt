package com.browntowndev.enclave.core.infrastructure.data.mapper.message

import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private val mapperJson = Json { ignoreUnknownKeys = true }

/**
 * Maps one stored segment row to the domain, purely. Unknown kinds and
 * malformed TOOL_CALLS payloads are skipped (null) and never coerced to
 * assistant text, so a newer payload read by an
 * older build degrades to omitting that segment instead of showing raw payload.
 */
fun MessageTranscriptSegmentEntity.toDomain(): MessageTranscriptSegment? =
    when (kind) {
        MessageTranscriptKindEntity.THINKING ->
            MessageTranscriptSegment.Thinking(
                ordinal = ordinal,
                text = text,
                thinkingDurationSeconds = thinkingDurationSeconds,
                thinkingStartTime = thinkingStartTime,
                thinkingEndTime = thinkingEndTime,
            )
        MessageTranscriptKindEntity.ASSISTANT_TEXT ->
            MessageTranscriptSegment.AssistantText(
                ordinal = ordinal,
                text = text,
            )
        MessageTranscriptKindEntity.TOOL_CALLS ->
            decodeToolCalls(text)?.let { calls ->
                MessageTranscriptSegment.ToolCalls(ordinal = ordinal, calls = calls)
            }
        MessageTranscriptKindEntity.USER_STEER -> decodeUserSteer(ordinal, text)
        else -> null
    }

/**
 * A consumed steer row is the canonical persisted [MessageTranscriptSegment.UserSteer]
 * (ENC-1210): the steer store writes it at consume time with
 * [SteerRowCodec]-encoded text, and [toEntity] below writes the same form, so
 * decode is the single path. Anything that does not decode as a CONSUMED
 * codec payload — pending/degraded rows, or still-encrypted text — is not
 * transcript and maps to null, never to raw payload text.
 */
private fun decodeUserSteer(
    ordinal: Int,
    text: String,
): MessageTranscriptSegment.UserSteer? {
    val decoded = SteerRowCodec.decode(text) ?: return null
    return if (decoded.first == SteerPhase.CONSUMED) {
        MessageTranscriptSegment.UserSteer(ordinal = ordinal, verbatim = decoded.third)
    } else {
        null
    }
}

fun MessageTranscriptSegment.toEntity(
    messageId: MessageId,
    id: String,
): MessageTranscriptSegmentEntity =
    when (this) {
        is MessageTranscriptSegment.Thinking ->
            MessageTranscriptSegmentEntity(
                id = id,
                messageId = messageId,
                ordinal = ordinal,
                kind = MessageTranscriptKindEntity.THINKING,
                text = text,
                thinkingStartTime = thinkingStartTime,
                thinkingEndTime = thinkingEndTime,
                thinkingDurationSeconds = thinkingDurationSeconds,
                pendingSync = 0,
                updatedAt = 0L,
                deleted = false,
            )
        is MessageTranscriptSegment.AssistantText ->
            MessageTranscriptSegmentEntity(
                id = id,
                messageId = messageId,
                ordinal = ordinal,
                kind = MessageTranscriptKindEntity.ASSISTANT_TEXT,
                text = text,
                thinkingStartTime = null,
                thinkingEndTime = null,
                thinkingDurationSeconds = null,
                pendingSync = 0,
                updatedAt = 0L,
                deleted = false,
            )
        is MessageTranscriptSegment.ToolCalls ->
            MessageTranscriptSegmentEntity(
                id = id,
                messageId = messageId,
                ordinal = ordinal,
                kind = MessageTranscriptKindEntity.TOOL_CALLS,
                text = encodeToolCalls(calls),
                thinkingStartTime = null,
                thinkingEndTime = null,
                thinkingDurationSeconds = null,
                pendingSync = 0,
                updatedAt = 0L,
                deleted = false,
            )
        is MessageTranscriptSegment.UserSteer -> userSteerEntity(messageId, id, this)
    }

/**
 * Same codec form the steer store persists, so both writers produce rows the
 * single decode path reads back. The codec chatId slot carries no segment
 * meaning here (the entity's messageId owns linkage), so it stays empty.
 */
private fun userSteerEntity(
    messageId: MessageId,
    id: String,
    segment: MessageTranscriptSegment.UserSteer,
): MessageTranscriptSegmentEntity =
    MessageTranscriptSegmentEntity(
        id = id,
        messageId = messageId,
        ordinal = segment.ordinal,
        kind = MessageTranscriptKindEntity.USER_STEER,
        text =
            SteerRowCodec.encode(
                phase = SteerPhase.CONSUMED,
                chatId = "",
                verbatim = segment.verbatim,
            ),
        thinkingStartTime = null,
        thinkingEndTime = null,
        thinkingDurationSeconds = null,
        pendingSync = 0,
        updatedAt = 0L,
        deleted = false,
    )

private fun encodeToolCalls(calls: List<ToolCallRecord>): String =
    buildJsonObject {
        putJsonArray("calls") {
            calls.forEach { call ->
                add(
                    buildJsonObject {
                        put("callId", call.callId)
                        put("toolName", call.toolName)
                        put("status", call.status.name)
                        call.startedAtMs?.let { put("startedAtMs", it) }
                        call.durationMs?.let { put("durationMs", it) }
                        put("argumentsJson", call.argumentsJson)
                        put("argumentsTruncated", call.argumentsTruncated)
                        call.summary?.let { put("summary", it) }
                        call.detailJson?.let { put("detailJson", it) }
                        call.resultJson?.let { put("resultJson", it) }
                        put("resultTruncated", call.resultTruncated)
                        call.failureMessage?.let { put("failureMessage", it) }
                    },
                )
            }
        }
    }.toString()

private fun decodeToolCalls(payload: String): List<ToolCallRecord>? =
    try {
        val callsElement = mapperJson.parseToJsonElement(payload).jsonObject["calls"] as? JsonArray ?: return null
        callsElement.map { element -> decodeToolCall(element.jsonObject) }
    } catch (_: Exception) {
        null
    }

private fun decodeToolCall(obj: JsonObject): ToolCallRecord =
    ToolCallRecord(
        callId = obj.stringField("callId").orEmpty(),
        toolName = obj.stringField("toolName").orEmpty(),
        status =
            obj.stringField("status")?.let { runCatching { ToolCallStatus.valueOf(it) }.getOrNull() }
                ?: ToolCallStatus.INTERRUPTED,
        startedAtMs = obj.longField("startedAtMs"),
        durationMs = obj.longField("durationMs"),
        argumentsJson = obj.stringField("argumentsJson").orEmpty(),
        argumentsTruncated = obj.booleanField("argumentsTruncated") ?: false,
        summary = obj.stringField("summary"),
        detailJson = obj.stringField("detailJson"),
        resultJson = obj.stringField("resultJson"),
        resultTruncated = obj.booleanField("resultTruncated") ?: false,
        failureMessage = obj.stringField("failureMessage"),
    )

private fun JsonObject.stringField(name: String): String? = (this[name] as? JsonPrimitive)?.content

private fun JsonObject.longField(name: String): Long? = (this[name] as? JsonPrimitive)?.longOrNull

private fun JsonObject.booleanField(name: String): Boolean? = (this[name] as? JsonPrimitive)?.booleanOrNull
