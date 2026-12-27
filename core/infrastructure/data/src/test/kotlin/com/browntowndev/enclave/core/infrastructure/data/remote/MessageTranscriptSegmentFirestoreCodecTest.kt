@file:Suppress("ForbiddenMockKInTests")
// MockK is used only for com.google.firebase.firestore.DocumentSnapshot, a Firebase SDK class with no public constructor (ENC-28).

package com.browntowndev.enclave.core.infrastructure.data.remote

import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toEntity
import com.browntowndev.enclave.core.infrastructure.data.security.CryptoAtRestEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.Base64

@DisplayName("MessageTranscriptSegmentFirestoreCodec")
class MessageTranscriptSegmentFirestoreCodecTest {
    @Test
    @DisplayName("round trip preserves assistant text without thinking metadata")
    fun roundTripAssistantTextWithoutThinkingMetadata() {
        val entity =
            MessageTranscriptSegmentEntity(
                id = "seg-a",
                messageId = MessageId("msg-1"),
                ordinal = 0,
                kind = MessageTranscriptKindEntity.ASSISTANT_TEXT,
                text = "visible answer",
                thinkingStartTime = null,
                thinkingEndTime = null,
                thinkingDurationSeconds = null,
                pendingSync = 1,
                updatedAt = 777L,
                deleted = false,
            )
        val map = messageTranscriptSegmentToFirestoreMap(entity, "chat-z", entity.text)
        val doc = transcriptSegmentDoc(entity.id, map)

        val back = messageTranscriptSegmentFromFirestore(doc) { doc.getString("text") }

        assertEquals(entity.copy(pendingSync = 0), back)
    }

    @Test
    @DisplayName("round trip preserves thinking segment and optional timestamps")
    fun roundTripThinkingSegmentWithOptionalTimestamps() {
        val entity =
            MessageTranscriptSegmentEntity(
                id = "seg-b",
                messageId = MessageId("msg-2"),
                ordinal = 1,
                kind = MessageTranscriptKindEntity.THINKING,
                text = "chain of thought…",
                thinkingStartTime = 100L,
                thinkingEndTime = 200L,
                thinkingDurationSeconds = 42L,
                pendingSync = 1,
                updatedAt = 888L,
                deleted = false,
            )
        val map = messageTranscriptSegmentToFirestoreMap(entity, "chat-y", entity.text)
        val doc = transcriptSegmentDoc(entity.id, map)

        val back = messageTranscriptSegmentFromFirestore(doc) { doc.getString("text") }

        assertEquals(entity.copy(pendingSync = 0), back)
    }

    @Test
    @DisplayName("round trip preserves encrypted tool calls segment with all terminal statuses")
    fun roundTripToolCallsSegmentEncrypted() {
        val healer = SensitivePersistenceSelfHealer(TransformingEncryptionService(), FakeLoggingPort())
        val segment =
            MessageTranscriptSegment.ToolCalls(
                ordinal = 1,
                calls =
                    listOf(
                        ToolCallRecord(
                            callId = "c-done",
                            toolName = "web_search",
                            status = ToolCallStatus.COMPLETED,
                            startedAtMs = 100L,
                            durationMs = 42L,
                            argumentsJson = """{"query":"SECRET_ARGS_MARKER_COMPLETED"}""",
                            summary = "done",
                            resultJson = """{"hits":"SECRET_RESULT_MARKER_COMPLETED"}""",
                        ),
                        ToolCallRecord(
                            callId = "c-failed",
                            toolName = "web_search",
                            status = ToolCallStatus.FAILED,
                            startedAtMs = 110L,
                            durationMs = 3L,
                            argumentsJson = """{"query":"SECRET_ARGS_MARKER_FAILED"}""",
                            resultJson = """{"error":"SECRET_RESULT_MARKER_FAILED"}""",
                            failureMessage = "boom",
                        ),
                        ToolCallRecord(
                            callId = "c-cancelled",
                            toolName = "web_fetch",
                            status = ToolCallStatus.CANCELLED,
                            argumentsJson = """{"url":"SECRET_ARGS_MARKER_CANCELLED"}""",
                            failureMessage = "Tool call did not finish",
                        ),
                        ToolCallRecord(
                            callId = "c-interrupted",
                            toolName = "web_fetch",
                            status = ToolCallStatus.INTERRUPTED,
                            argumentsJson = """{"url":"SECRET_ARGS_MARKER_INTERRUPTED"}""",
                            resultTruncated = true,
                        ),
                    ),
            )
        val entity = segment.toEntity(messageId = MessageId("msg-1"), id = "seg-tc")
        val encrypted = SensitiveEntityFieldEncryptors.encrypt(entity, healer)
        val map = messageTranscriptSegmentToFirestoreMap(encrypted, "chat-z", encrypted.text)

        assertEquals(MessageTranscriptKindEntity.TOOL_CALLS, map["kind"])
        val storedText = map["text"] as String
        assertNotEquals(entity.text, storedText)
        assertFalse(storedText.contains("SECRET_ARGS_MARKER"), "stored map leaks plaintext arguments")
        assertFalse(storedText.contains("SECRET_RESULT_MARKER"), "stored map leaks plaintext results")
        assertFalse(map.values.joinToString().contains("SECRET_ARGS_MARKER"), "stored map leaks plaintext arguments")

        val doc = transcriptSegmentDoc(entity.id, map)
        val backCipher = messageTranscriptSegmentFromFirestore(doc) { doc.getString("text") }
        val backPlain = SensitiveEntityFieldEncryptors.decrypt(backCipher!!, healer)

        assertEquals(segment, backPlain.toDomain())
    }

    @Test
    @DisplayName("fromFirestore returns null when chat_id is blank")
    fun fromFirestoreReturnsNullWhenChatIdMissing() {
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.getString("chat_id") } returns "   "
        assertNull(messageTranscriptSegmentFromFirestore(doc) { "ignored" })
    }

    private fun transcriptSegmentDoc(
        id: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val doc = mockk<DocumentSnapshot>()
        every { doc.id } returns id
        every { doc.getString("chat_id") } returns data["chat_id"] as String?
        every { doc.getString("message_id") } returns data["message_id"] as String?
        every { doc.getString("text") } returns data["text"] as String?
        every { doc.getString("kind") } returns data["kind"] as String?
        every { doc.getLong("ordinal") } returns (data["ordinal"] as Number).toLong()
        every { doc.getLong("updated_at") } returns data["updated_at"] as Long?
        every { doc.getBoolean("deleted") } returns data["deleted"] as Boolean?
        every { doc.contains("thinking_start_time") } returns data.containsKey("thinking_start_time")
        every { doc.getLong("thinking_start_time") } returns data["thinking_start_time"] as Long?
        every { doc.contains("thinking_end_time") } returns data.containsKey("thinking_end_time")
        every { doc.getLong("thinking_end_time") } returns data["thinking_end_time"] as Long?
        every { doc.contains("thinking_duration_seconds") } returns data.containsKey("thinking_duration_seconds")
        every { doc.getLong("thinking_duration_seconds") } returns data["thinking_duration_seconds"] as Long?
        return doc
    }

    /** Transforming fake: ciphertext never contains plaintext substrings. */
    private class TransformingEncryptionService : LocalDataEncryptionService {
        override fun encryptString(
            plaintext: String,
            aad: ByteArray,
        ): String =
            CryptoAtRestEncryptionService.ENVELOPE_PREFIX +
                Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))

        override fun decryptString(
            stored: String,
            aad: ByteArray,
        ): String =
            String(
                Base64.getDecoder().decode(stored.removePrefix(CryptoAtRestEncryptionService.ENVELOPE_PREFIX)),
                Charsets.UTF_8,
            )

        override fun isEncrypted(stored: String): Boolean =
            stored.startsWith(CryptoAtRestEncryptionService.ENVELOPE_PREFIX)
    }
}
