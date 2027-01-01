package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessagePersistPayload
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toDomain
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toEntity
import com.browntowndev.enclave.core.infrastructure.data.repository.createFrameworkInMemoryEnclaveDatabase
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.Date

/**
 * ENC-1194 slice G durable outcomes (E12/E13): a FAILED turn persists
 * FAILED + failure_kind and reads back failed; a CANCELLED turn persists
 * CANCELLED. The read path is entity -&gt; domain, as a fresh process sees it.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class DurableOutcomeMessagePersistTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: MessageDao

    @BeforeEach
    fun setup() {
        database =
            createFrameworkInMemoryEnclaveDatabase(
                ApplicationProvider.getApplicationContext(),
            )
        dao = database.messageDao()
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    @Test
    fun `E12 failed persist round-trips FAILED state and failure kind`() =
        runTest {
            seedAssistant(MessageId("assistant-failed"))

            dao.persistAllMessageData(
                payload(
                    id = MessageId("assistant-failed"),
                    state = MessageState.FAILED,
                    failureKind = "BUSY",
                    failureCorrelationId = "A7F3-92C1",
                ),
            )

            val readBack = requireNotNull(dao.getMessageById(MessageId("assistant-failed"))).message.toDomain()
            assertEquals(MessageState.FAILED, readBack.messageState)
            assertEquals("BUSY", readBack.failureKind)
            assertEquals("A7F3-92C1", readBack.failureCorrelationId)
            assertEquals("A7F3-92C1", readBack.toEntity().failureCorrelationId)
            assertEquals("partial answer", readBack.content.text)
        }

    @Test
    fun `E13 cancelled persist round-trips CANCELLED state`() =
        runTest {
            seedAssistant(MessageId("assistant-cancelled"))

            dao.persistAllMessageData(
                payload(
                    id = MessageId("assistant-cancelled"),
                    state = MessageState.CANCELLED,
                    failureKind = null,
                ),
            )

            val readBack = requireNotNull(dao.getMessageById(MessageId("assistant-cancelled"))).message.toDomain()
            assertEquals(MessageState.CANCELLED, readBack.messageState)
            assertNull(readBack.failureKind)
            assertNull(readBack.failureCorrelationId)
        }

    @Test
    fun `finished persist clears any previous failure kind`() =
        runTest {
            seedAssistant(MessageId("assistant-retry"))
            dao.persistAllMessageData(
                payload(
                    id = MessageId("assistant-retry"),
                    state = MessageState.FAILED,
                    failureKind = "BUSY",
                    failureCorrelationId = "A7F3-92C1",
                ),
            )

            dao.persistAllMessageData(
                payload(
                    id = MessageId("assistant-retry"),
                    state = MessageState.COMPLETE,
                    failureKind = null,
                ),
            )

            val readBack = requireNotNull(dao.getMessageById(MessageId("assistant-retry"))).message.toDomain()
            assertEquals(MessageState.COMPLETE, readBack.messageState)
            assertNull(readBack.failureKind)
            assertNull(readBack.failureCorrelationId)
        }

    private fun payload(
        id: MessageId,
        state: MessageState,
        failureKind: String?,
        failureCorrelationId: String? = null,
    ): MessagePersistPayload =
        MessagePersistPayload(
            messageId = id,
            modelType = ModelType.DEFAULT,
            thinkingStartTime = 0L,
            thinkingEndTime = 0L,
            thinkingDuration = null,
            thinkingRaw = null,
            content = "partial answer",
            messageState = state,
            failureKind = failureKind,
            failureCorrelationId = failureCorrelationId,
            pipelineStep = null,
        )

    private suspend fun seedAssistant(id: MessageId) {
        database.chatDao().upsert(
            ChatEntity(
                id = ChatId("chat-durable"),
                name = "Test Chat",
                created = Date(),
                lastModified = Date(),
                pinned = false,
            ),
        )
        dao.upsert(
            MessageEntity(
                id = id,
                chatId = ChatId("chat-durable"),
                role = Role.ASSISTANT,
                messageState = MessageState.PROCESSING,
                content = "",
                createdAt = null,
            ),
        )
    }
}
