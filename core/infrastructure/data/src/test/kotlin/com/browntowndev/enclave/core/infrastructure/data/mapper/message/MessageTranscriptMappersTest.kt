package com.browntowndev.enclave.core.infrastructure.data.mapper.message

import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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

        val entity = requireNotNull(segment.toEntity(messageId = MessageId("msg-1"), id = "seg-1"))

        assertEquals(MessageTranscriptKindEntity.TOOL_CALLS, entity.kind)
        assertEquals(segment, entity.toDomain())
    }

    @Test
    fun `user steer has no entity writer and consumed rows decode from codec form`() {
        val segment = MessageTranscriptSegment.UserSteer(ordinal = 3, verbatim = "use the rust engine")

        // F2: the steer store is the single writer; the mapper never writes.
        assertNull(segment.toEntity(messageId = MessageId("msg-1"), id = "seg-3"))

        val consumedRow =
            MessageTranscriptSegmentEntity(
                id = "steer-1",
                messageId = MessageId("msg-1"),
                ordinal = 3,
                kind = MessageTranscriptKindEntity.USER_STEER,
                text =
                    SteerRowCodec.encode(
                        phase = SteerPhase.CONSUMED,
                        chatId = "chat-1",
                        verbatim = "use the rust engine",
                    ),
            )
        assertEquals(segment, consumedRow.toDomain())
    }

    @Test
    fun `undecodable user steer text is skipped never verbatim`() {
        val entity =
            MessageTranscriptSegmentEntity(
                id = "seg-z",
                messageId = MessageId("msg-1"),
                ordinal = 1,
                kind = MessageTranscriptKindEntity.USER_STEER,
                text = "PCENC:v1:aes-gcm:not-decrypted",
            )

        assertNull(entity.toDomain())
    }

    @Test
    fun `consumed steer store row decodes to verbatim user steer`() {
        val entity =
            MessageTranscriptSegmentEntity(
                id = "steer-1",
                messageId = MessageId("msg-1"),
                ordinal = 2,
                kind = MessageTranscriptKindEntity.USER_STEER,
                text =
                    SteerRowCodec.encode(
                        phase = com.browntowndev.enclave.domain.model.chat.SteerPhase.CONSUMED,
                        chatId = "chat-1",
                        verbatim = "actually use rust",
                    ),
            )

        assertEquals(
            MessageTranscriptSegment.UserSteer(ordinal = 2, verbatim = "actually use rust"),
            entity.toDomain(),
        )
    }

    @Test
    fun `pending steer store row is not transcript`() {
        val entity =
            MessageTranscriptSegmentEntity(
                id = "steer-2",
                messageId = MessageId("msg-1"),
                ordinal = -1,
                kind = MessageTranscriptKindEntity.USER_STEER,
                text =
                    SteerRowCodec.encode(
                        phase = com.browntowndev.enclave.domain.model.chat.SteerPhase.PENDING,
                        chatId = "chat-1",
                        verbatim = "waiting",
                    ),
            )

        assertNull(entity.toDomain())
    }

    @Test
    fun `unknown segment kind is skipped never assistant text`() {
        val entity =
            MessageTranscriptSegmentEntity(
                id = "seg-x",
                messageId = MessageId("msg-1"),
                ordinal = 0,
                kind = "FUTURE_KIND",
                text = "payload",
            )

        val domain = entity.toDomain()

        assertNull(domain)
    }

    @Test
    fun `malformed tool calls payload is skipped`() {
        val entity =
            MessageTranscriptSegmentEntity(
                id = "seg-y",
                messageId = MessageId("msg-1"),
                ordinal = 1,
                kind = MessageTranscriptKindEntity.TOOL_CALLS,
                text = "not json",
            )

        assertNull(entity.toDomain())
    }
}
