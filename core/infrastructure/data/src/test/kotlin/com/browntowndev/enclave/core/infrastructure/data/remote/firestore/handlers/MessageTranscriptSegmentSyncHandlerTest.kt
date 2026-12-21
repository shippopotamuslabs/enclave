@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FakeMessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class MessageTranscriptSegmentSyncHandlerTest {
    @Test
    fun `upsertLocal skips segment whose parent message is missing`() =
        runTest {
            val segmentDao = FakeMessageTranscriptSegmentDao()
            val handler = handlerWith(FakeMessageDaos(), segmentDao)
            val entity = segmentEntity()

            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertTrue(
                segmentDao.entities.isEmpty() && segmentDao.upsertCalls.isEmpty(),
                "orphaned segment must not be written, was ${segmentDao.entities}",
            )
            val reason =
                (outcome as? UpsertLocalOutcome.Skipped)?.reason
                    ?: error("expected a typed Skipped outcome, was $outcome")
            assertTrue(
                reason.contains(entity.id) && reason.contains(entity.messageId.value),
                "expected the skip reason to name the segment and its message, was $reason",
            )
        }

    @Test
    fun `upsertLocal skips child before parent then applies on re-apply after parent lands`() =
        runTest {
            val messageDaos = FakeMessageDaos()
            val segmentDao = FakeMessageTranscriptSegmentDao()
            val handler = handlerWith(messageDaos, segmentDao)
            val entity = segmentEntity()

            val first = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(first is UpsertLocalOutcome.Skipped, "child before parent must skip, was $first")
            assertTrue(segmentDao.entities.isEmpty(), "nothing may be inserted before the parent lands")

            messageDaos.store.putMessage(parentMessage())
            val second = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertEquals(UpsertLocalOutcome.Applied, second)
            assertEquals(entity, segmentDao.entities[entity.id])
        }

    @Test
    fun `upsertLocal writes segment when parent message is soft-deleted`() =
        runTest {
            val messageDaos = FakeMessageDaos()
            messageDaos.store.putMessage(parentMessage(deleted = true))
            val segmentDao = FakeMessageTranscriptSegmentDao()
            val handler = handlerWith(messageDaos, segmentDao)
            val entity = segmentEntity()

            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertEquals(UpsertLocalOutcome.Applied, outcome)
            assertEquals(entity, segmentDao.entities[entity.id])
        }

    private fun handlerWith(
        messageDaos: FakeMessageDaos,
        segmentDao: FakeMessageTranscriptSegmentDao,
    ): MessageTranscriptSegmentSyncHandler =
        MessageTranscriptSegmentSyncHandler(
            testSyncContext(
                daos =
                    testFirestoreSyncDaos(
                        messageDao = messageDaos.dao,
                        messageTranscriptSegmentDao = segmentDao,
                    ),
            ),
        )

    private fun segmentEntity() =
        MessageTranscriptSegmentEntity(
            id = "segment-1",
            messageId = MessageId("message-1"),
            ordinal = 0,
            kind = MessageTranscriptKindEntity.ASSISTANT_TEXT,
            text = "hello",
            updatedAt = 1L,
        )

    private fun parentMessage(deleted: Boolean = false) =
        MessageEntity(
            id = MessageId("message-1"),
            chatId = ChatId("chat-1"),
            content = "content",
            role = Role.ASSISTANT,
            messageState = MessageState.COMPLETE,
            deleted = deleted,
        )
}
