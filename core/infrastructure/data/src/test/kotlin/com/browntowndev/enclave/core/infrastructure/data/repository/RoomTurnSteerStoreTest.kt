package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.message.toDomain
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.core.infrastructure.data.security.PrefixLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.util.SystemClock
import java.util.Date
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
class RoomTurnSteerStoreTest {
    private val chatId = ChatId("chat-steer")
    private val assistantMessageId = MessageId("assistant")
    private val healer: SensitivePersistenceSelfHealer = testSensitiveSelfHealer(PrefixLocalDataEncryptionService())
    private lateinit var database: EnclaveDatabase
    private lateinit var store: RoomTurnSteerStore

    @BeforeEach
    fun setup() {
        database = createFrameworkInMemoryEnclaveDatabase(ApplicationProvider.getApplicationContext())
        store =
            RoomTurnSteerStore(
                segments = database.messageTranscriptSegmentDao(),
                steers = database.steerSegmentDao(),
                clock = SystemClock(),
                healer = healer,
            )
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    @Test
    fun `pending steer round-trips through sqlite and is not assistant text`() =
        runTest {
            seedAssistant()
            val verbatim = "line one\n${SteeringEnvelope.MARKER}\nline two"
            val row = pendingRow(SteerId("steer-1"), verbatim)
            assertTrue(store.insertPending(row))

            val loaded = store.load(row.id)
            assertEquals(SteerPhase.PENDING, loaded?.phase)
            assertEquals(verbatim, loaded?.verbatim)
            assertEquals(chatId, loaded?.chatId)
            assertEquals(SteerRowText.UNPLACED_ORDINAL, loaded?.ordinal)
            val entity = database.messageTranscriptSegmentDao().getById(row.id.value)
            assertEquals(MessageTranscriptKindEntity.USER_STEER, entity?.kind)
            assertTrue(entity!!.text.startsWith("PCENC:v1:aes-gcm:"))
            assertFalse(entity.text.contains(verbatim))
            assertNull(entity.toDomain())
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            SensitiveEntityFieldEncryptors.decrypt(entity, healer, repairs)
            assertTrue(repairs.isEmpty())
            assertEquals(verbatim, store.load(row.id)?.verbatim)
        }

    // ENC-1355: many pending steers queue for one assistant message; only a
    // duplicate steer id refuses the insert.
    @Test
    fun `second pending insert for the same assistant message queues behind the first`() =
        runTest {
            seedAssistant()
            val first = pendingRow(SteerId("steer-1"), "first")
            val second = pendingRow(SteerId("steer-2"), "second")
            assertTrue(store.insertPending(first))
            assertTrue(store.insertPending(second))
            assertFalse(store.insertPending(pendingRow(SteerId("steer-1"), "duplicate id")))

            assertEquals("first", store.load(first.id)?.verbatim)
            assertEquals(listOf(first.id, second.id), store.pending().map { it.id })
        }

    // ENC-1355: pending() reads back in submission order, and consuming the
    // middle row keeps the order of the rest.
    @Test
    fun `pending reads FIFO and consuming the middle row keeps the order of the rest`() =
        runTest {
            seedAssistant()
            val first = pendingRow(SteerId("steer-1"), "alpha")
            val second = pendingRow(SteerId("steer-2"), "bravo")
            val third = pendingRow(SteerId("steer-3"), "charlie")
            assertTrue(store.insertPending(first))
            assertTrue(store.insertPending(second))
            assertTrue(store.insertPending(third))
            assertEquals(listOf(first.id, second.id, third.id), store.pending().map { it.id })

            assertTrue(
                store.transition(second.copy(phase = SteerPhase.CONSUMED, ordinal = 1), SteerPhase.PENDING),
            )

            assertEquals(listOf(first.id, third.id), store.pending().map { it.id })
            assertEquals(listOf("alpha", "charlie"), store.pending().map { it.verbatim })
        }

    // ENC-1355: verbatim edits land only on pending rows, in place, without
    // disturbing the queue order.
    @Test
    fun `update pending verbatim rewrites only pending rows and keeps queue order`() =
        runTest {
            seedAssistant()
            val first = pendingRow(SteerId("steer-1"), "alpha")
            val second = pendingRow(SteerId("steer-2"), "bravo")
            assertTrue(store.insertPending(first))
            assertTrue(store.insertPending(second))

            assertTrue(store.updatePendingVerbatim(second.id, "bravo edited"))

            assertEquals("bravo edited", store.load(second.id)?.verbatim)
            assertEquals(listOf(first.id, second.id), store.pending().map { it.id })
            assertEquals(listOf("alpha", "bravo edited"), store.pending().map { it.verbatim })

            assertTrue(store.transition(first.copy(phase = SteerPhase.CONSUMED, ordinal = 1), SteerPhase.PENDING))
            assertFalse(store.updatePendingVerbatim(first.id, "too late"))
            assertEquals("alpha", store.load(first.id)?.verbatim)
            assertFalse(store.updatePendingVerbatim(SteerId("ghost"), "nobody"))
        }

    @Test
    fun `consume compare-and-set commits once`() =
        runTest {
            seedAssistant()
            val row = pendingRow(SteerId("steer-1"), "ship it")
            assertTrue(store.insertPending(row))
            val consumed = row.copy(phase = SteerPhase.CONSUMED, ordinal = 2)

            assertTrue(store.transition(consumed, SteerPhase.PENDING))
            assertFalse(store.transition(consumed, SteerPhase.PENDING))

            assertEquals(SteerPhase.CONSUMED, store.load(row.id)?.phase)
            assertEquals(2, store.load(row.id)?.ordinal)
            assertTrue(store.pending().isEmpty())
        }

    @Test
    fun `transition from a phase the row is not in does not write`() =
        runTest {
            seedAssistant()
            val row = pendingRow(SteerId("steer-1"), "keep")
            assertTrue(store.insertPending(row))
            val skipped = row.copy(phase = SteerPhase.CONSUMED, ordinal = 1)

            assertFalse(store.transition(skipped, SteerPhase.CONSUMED))

            assertEquals(SteerPhase.PENDING, store.load(row.id)?.phase)
            assertEquals(SteerRowText.UNPLACED_ORDINAL, store.load(row.id)?.ordinal)
        }

    @Test
    fun `replacing assistant segments does not delete the steering row`() =
        runTest {
            seedAssistant()
            val row = pendingRow(SteerId("steer-1"), "keep me")
            assertTrue(store.insertPending(row))
            val dao = database.messageTranscriptSegmentDao()
            dao.replaceSegmentsForMessage(
                assistantMessageId,
                listOf(
                    MessageTranscriptSegmentEntity(
                        id = "answer-1",
                        messageId = assistantMessageId,
                        ordinal = 0,
                        kind = MessageTranscriptKindEntity.ASSISTANT_TEXT,
                        text = "partial",
                    ),
                ),
            )

            assertEquals(SteerPhase.PENDING, store.load(row.id)?.phase)
            assertEquals("keep me", store.load(row.id)?.verbatim)
            assertEquals("partial", dao.getById("answer-1")?.text)
        }

    @Test
    fun `retract soft-deletes the row`() =
        runTest {
            seedAssistant()
            val first = pendingRow(SteerId("steer-1"), "undo")
            assertTrue(store.insertPending(first))
            val retracted = first.copy(phase = SteerPhase.RETRACTED)

            assertTrue(store.transition(retracted, SteerPhase.PENDING))

            val entity = database.messageTranscriptSegmentDao().getById(first.id.value)
            assertEquals(true, entity?.deleted)
            assertEquals(SteerPhase.RETRACTED, store.load(first.id)?.phase)
            assertTrue(store.pending().isEmpty())
            assertTrue(store.insertPending(pendingRow(SteerId("steer-2"), "next")))
            assertEquals(listOf(SteerId("steer-2")), store.pending().map { it.id })
        }

    private suspend fun seedAssistant() {
        database.chatDao().upsert(
            ChatEntity(
                id = chatId,
                name = "Steer",
                created = Date(0),
                lastModified = Date(0),
                pinned = false,
            ),
        )
        database.messageDao().upsert(
            MessageEntity(
                id = assistantMessageId,
                chatId = chatId,
                role = Role.ASSISTANT,
                messageState = MessageState.PROCESSING,
                content = "",
                createdAt = null,
            ),
        )
    }

    private fun pendingRow(
        id: SteerId,
        verbatim: String,
    ): SteerRow =
        SteerRow(
            id = id,
            assistantMessageId = assistantMessageId,
            chatId = chatId,
            phase = SteerPhase.PENDING,
            verbatim = verbatim,
            ordinal = SteerRowText.UNPLACED_ORDINAL,
        )
}
