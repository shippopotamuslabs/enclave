@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileEntity
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageWithFiles
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FakeMessageDaoBundle
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.artifact.MimeType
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
class MessageFileSyncHandlerTest {
    @Test
    fun `toFirestore includes chat id required by fromFirestore and dependency resolution`() =
        runTest {
            val messageDaoBundle = FakeMessageDaoBundle(FakeEnclaveDatabase())
            messageDaoBundle.stubMessageById(
                MessageWithFiles(
                    message =
                        MessageEntity(
                            id = MessageId("message-1"),
                            chatId = ChatId("chat-1"),
                            content = "content",
                            role = Role.USER,
                            messageState = MessageState.COMPLETE,
                        ),
                    files = emptyList(),
                ),
            )
            val handler = MessageFileSyncHandler(createContext(messageDaoBundle.messageDao))

            val payload =
                handler.toFirestore(
                    MessageFileEntity(
                        id = "file-1",
                        messageId = "message-1",
                        name = "notes.txt",
                        content = "notes",
                        mimeType = MimeType.PLAIN_TEXT,
                    ),
                )

            assertEquals("message-1", payload["message_id"])
            assertEquals("chat-1", payload["chat_id"])
        }

    @Test
    fun `upsertLocal skips file whose parent message is missing`() =
        runTest {
            val fileDao = FakeMessageFileDao()
            val handler = handlerWith(FakeMessageDaos(), fileDao)
            val entity = fileEntity()

            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertTrue(fileDao.filesById.isEmpty(), "orphaned file must not be written, was ${fileDao.filesById}")
            val reason =
                (outcome as? UpsertLocalOutcome.Skipped)?.reason
                    ?: error("expected a typed Skipped outcome, was $outcome")
            assertTrue(
                reason.contains(entity.id) && reason.contains(entity.messageId),
                "expected the skip reason to name the file and its message, was $reason",
            )
        }

    @Test
    fun `upsertLocal skips child before parent then applies on re-apply after parent lands`() =
        runTest {
            val messageDaos = FakeMessageDaos()
            val fileDao = FakeMessageFileDao()
            val handler = handlerWith(messageDaos, fileDao)
            val entity = fileEntity()

            val first = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(first is UpsertLocalOutcome.Skipped, "child before parent must skip, was $first")
            assertTrue(fileDao.filesById.isEmpty(), "nothing may be inserted before the parent lands")

            messageDaos.store.putMessage(parentMessage())
            val second = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertEquals(UpsertLocalOutcome.Applied, second)
            assertEquals(entity.copy(pendingSync = 0), fileDao.filesById[entity.id])
        }

    @Test
    fun `upsertLocal writes file when parent message is soft-deleted`() =
        runTest {
            val messageDaos = FakeMessageDaos()
            messageDaos.store.putMessage(parentMessage(deleted = true))
            val fileDao = FakeMessageFileDao()
            val handler = handlerWith(messageDaos, fileDao)
            val entity = fileEntity()

            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertEquals(UpsertLocalOutcome.Applied, outcome)
            assertEquals(entity.copy(pendingSync = 0), fileDao.filesById[entity.id])
        }

    private fun handlerWith(
        messageDaos: FakeMessageDaos,
        fileDao: FakeMessageFileDao,
    ): MessageFileSyncHandler =
        MessageFileSyncHandler(
            testSyncContext(
                daos = testFirestoreSyncDaos(messageDao = messageDaos.dao, messageFileDao = fileDao),
            ),
        )

    private fun fileEntity() =
        MessageFileEntity(
            id = "file-1",
            messageId = "message-1",
            name = "notes.txt",
            content = "notes",
            mimeType = MimeType.PLAIN_TEXT,
            updatedAt = 1L,
        )

    private fun parentMessage(deleted: Boolean = false) =
        MessageEntity(
            id = MessageId("message-1"),
            chatId = ChatId("chat-1"),
            content = "content",
            role = Role.USER,
            messageState = MessageState.COMPLETE,
            deleted = deleted,
        )

    private fun createContext(messageDao: MessageDao): FirestoreSyncContext =
        testSyncContext(daos = testFirestoreSyncDaos(messageDao = messageDao))
}
