package com.browntowndev.enclave.core.infrastructure.data.mapper.message

import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MessageTranscriptMappersTest {
    @Test
    fun `tool calls segment round trips through entity payload`() {
        val segment =
            MessageTranscriptSegment.ToolCalls(
                ordinal = 2,
                calls =
                    listOf(
                        ToolCallRecord(
                            callId = "c1",
                            toolName = "web_search",
                            status = ToolCallStatus.COMPLETED,
                            startedAtMs = 100L,
                            durationMs = 42L,
                            argumentsJson = """{"query":"cats"}""",
                            summary = "Searched the web for \"cats\" - 1 result",
                            detailJson = """{"query":"cats","count":1}""",
                            resultJson = """{"results":[]}""",
                            resultTruncated = false,
                        ),
                        ToolCallRecord(
                            callId = "c2",
                            toolName = "web_search",
                            status = ToolCallStatus.FAILED,
                            startedAtMs = 110L,
                            durationMs = 3L,
                            argumentsJson = "{}",
                            argumentsTruncated = true,
                            resultJson = """{"error":"network_unavailable"}""",
                            resultTruncated = true,
                            failureMessage = "network_unavailable",
                        ),
                    ),
            )

        val entity = segment.toEntity(messageId = MessageId("msg-1"), id = "seg-1")

        assertEquals(MessageTranscriptKindEntity.TOOL_CALLS, entity.kind)
        assertEquals(segment, entity.toDomain())
    }

    @Test
    fun `unknown segment kind is skipped and logged never assistant text`() {
        val logging = FakeLoggingPort()
        val entity =
            MessageTranscriptSegmentEntity(
                id = "seg-x",
                messageId = MessageId("msg-1"),
                ordinal = 0,
                kind = "FUTURE_KIND",
                text = "payload",
            )

        val domain = entity.toDomain(logging)

        assertNull(domain)
        assertTrue(logging.warningCalls.any { it.second.contains("FUTURE_KIND") }, logging.warningCalls.toString())
    }

    @Test
    fun `malformed tool calls payload is skipped and logged`() {
        val logging = FakeLoggingPort()
        val entity =
            MessageTranscriptSegmentEntity(
                id = "seg-y",
                messageId = MessageId("msg-1"),
                ordinal = 1,
                kind = MessageTranscriptKindEntity.TOOL_CALLS,
                text = "not json",
            )

        assertNull(entity.toDomain(logging))
        assertTrue(logging.warningCalls.isNotEmpty())
    }
}
