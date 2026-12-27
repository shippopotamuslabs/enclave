@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeChatDao
import com.browntowndev.enclave.core.infrastructure.data.FakeChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageWithFiles
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.Date

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ChatParentGuardTest {
    private fun chat(id: String = "chat-1") =
        ChatEntity(id = ChatId(id), name = "c", created = Date(0), lastModified = Date(0), pinned = false)

    private fun messageEntity(
        id: String,
        chatId: String = "chat-1",
        userMessageId: MessageId? = null,
    ) = MessageEntity(
        id = MessageId(id),
        chatId = ChatId(chatId),
        content = "x",
        role = Role.ASSISTANT,
        userMessageId = userMessageId,
        messageState = MessageState.COMPLETE,
        updatedAt = 1L,
    )

    private fun summary(lastSummarizedMessageId: MessageId?) =
        ChatSummaryEntity(
            chatId = ChatId("chat-1"),
            content = "s",
            lastSummarizedMessageId = lastSummarizedMessageId,
            createdAt = 0L,
            updatedAt = 1L,
        )

    @Test
    fun `chat summary skips when chat is missing then applies after chat lands`() =
        runTest {
            val chatDao = FakeChatDao()
            val summaryDao = FakeChatSummaryDao()
            val handler =
                ChatSummarySyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(chatDao = chatDao, chatSummaryDao = summaryDao)),
                )
            val entity = summary(lastSummarizedMessageId = null)
            val doc = mockk<DocumentSnapshot>(relaxed = true)

            val skipped = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && summaryDao.summariesById.isEmpty(), "was $skipped")

            chatDao.upsert(chat())
            val applied = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(applied is UpsertLocalOutcome.Applied && summaryDao.summariesById.isNotEmpty(), "was $applied")
        }

    @Test
    fun `chat summary skips when last summarized message is missing then applies after it lands`() =
        runTest {
            val chatDao = FakeChatDao()
            val summaryDao = FakeChatSummaryDao()
            val messageDaos = FakeMessageDaos()
            chatDao.upsert(chat())
            val handler =
                ChatSummarySyncHandler(
                    testSyncContext(
                        daos =
                            testFirestoreSyncDaos(
                                chatDao = chatDao,
                                chatSummaryDao = summaryDao,
                                messageDao = messageDaos.dao,
                            ),
                    ),
                )
            val entity = summary(lastSummarizedMessageId = MessageId("msg-1"))
            val doc = mockk<DocumentSnapshot>(relaxed = true)

            val skipped = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && summaryDao.summariesById.isEmpty(), "was $skipped")

            messageDaos.store.putMessage(messageEntity("msg-1"))
            val applied = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(applied is UpsertLocalOutcome.Applied && summaryDao.summariesById.isNotEmpty(), "was $applied")
        }

    @Test
    fun `message skips when chat is missing then applies after chat lands`() =
        runTest {
            val chatDao = FakeChatDao()
            val messageDaos = FakeMessageDaos()
            val handler =
                MessageSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(chatDao = chatDao, messageDao = messageDaos.dao)),
                )
            val entity = MessageWithFiles(message = messageEntity("msg-1"), files = emptyList())
            val doc = mockk<DocumentSnapshot>(relaxed = true)

            val skipped = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && messageDaos.command.upsertCalls.isEmpty(), "was $skipped")

            chatDao.upsert(chat())
            val applied = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && messageDaos.command.upsertCalls.size == 1,
                "was $applied",
            )
        }

    @Test
    fun `message skips when distinct user-message parent is missing then applies after it lands`() =
        runTest {
            val chatDao = FakeChatDao()
            val messageDaos = FakeMessageDaos()
            chatDao.upsert(chat())
            val handler =
                MessageSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(chatDao = chatDao, messageDao = messageDaos.dao)),
                )
            val entity =
                MessageWithFiles(
                    message = messageEntity("msg-2", userMessageId = MessageId("msg-1")),
                    files = emptyList(),
                )
            val doc = mockk<DocumentSnapshot>(relaxed = true)

            val skipped = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && messageDaos.command.upsertCalls.isEmpty(), "was $skipped")

            messageDaos.store.putMessage(messageEntity("msg-1"))
            val applied = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && messageDaos.command.upsertCalls.size == 1,
                "was $applied",
            )
        }

    @Test
    fun `message that is its own user-message parent does not skip against itself`() =
        runTest {
            val chatDao = FakeChatDao()
            val messageDaos = FakeMessageDaos()
            chatDao.upsert(chat())
            val handler =
                MessageSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(chatDao = chatDao, messageDao = messageDaos.dao)),
                )
            val entity =
                MessageWithFiles(
                    message = messageEntity("msg-1", userMessageId = MessageId("msg-1")),
                    files = emptyList(),
                )

            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(
                outcome is UpsertLocalOutcome.Applied && messageDaos.command.upsertCalls.size == 1,
                "was $outcome",
            )
        }

    @Test
    fun `studio media skips when album is missing then applies after album lands`() =
        runTest {
            val folderDao = FakeLibraryFolderDao()
            val itemDao = FakeLibraryItemDao()
            val handler =
                StudioMediaSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(libraryFolderDao = folderDao, libraryItemDao = itemDao)),
                )
            val entity =
                LibraryItemEntity(
                    id = "media-1",
                    title = "p",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    folderId = "album-1",
                    createdAt = 0L,
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "u",
                    prompt = "p",
                    mediaType = "IMAGE",
                    updatedAt = 1L,
                )
            val doc = mockk<DocumentSnapshot>(relaxed = true)

            val skipped = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && itemDao.getItemById("media-1") == null, "was $skipped")

            folderDao.upsertFolder(
                id = "album-1",
                name = "A",
                segment = "MEDIA",
                createdAt = 1L,
                updatedAt = 1L,
                pendingSync = 0,
                deleted = false,
            )
            val applied = handler.upsertLocal(entity, doc, overwrite = false)
            assertTrue(applied is UpsertLocalOutcome.Applied && itemDao.getItemById("media-1") != null, "was $applied")
        }

    @Test
    fun `studio media with null album applies without an album`() =
        runTest {
            val itemDao = FakeLibraryItemDao()
            val handler =
                StudioMediaSyncHandler(
                    testSyncContext(daos = testFirestoreSyncDaos(libraryItemDao = itemDao)),
                )
            val entity =
                LibraryItemEntity(
                    id = "media-1",
                    title = "p",
                    mimeType = "image/png",
                    segment = "MEDIA",
                    folderId = null,
                    createdAt = 0L,
                    sourceKind = "STUDIO_MEDIA",
                    localUri = "u",
                    prompt = "p",
                    mediaType = "IMAGE",
                    updatedAt = 1L,
                )

            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(outcome is UpsertLocalOutcome.Applied && itemDao.getItemById("media-1") != null, "was $outcome")
        }
}
