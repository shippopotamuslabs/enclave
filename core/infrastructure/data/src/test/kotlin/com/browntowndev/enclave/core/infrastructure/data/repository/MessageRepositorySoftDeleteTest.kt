package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Date

/**
 * Soft-delete behavior asserted on the fake message store rows (the row
 * remains with deleted = true and drops out of the active query) and on
 * the recording sync trigger's call count.
 */
@Tag("slow")
class MessageRepositorySoftDeleteTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var messageDaos: FakeMessageDaos
    private lateinit var repository: MessageRepositoryImpl
    private lateinit var syncTrigger: RecordingCloudSyncTrigger

    @BeforeEach
    fun setup() {
        syncTrigger = RecordingCloudSyncTrigger()
        database = FakeEnclaveDatabase()
        messageDaos = FakeMessageDaos(database)
        repository =
            createMessageRepositoryImpl(
                syncTrigger = syncTrigger,
                messageDao = messageDaos.dao,
                messageVisionAnalysisDao = database.messageVisionAnalysisDao(),
                chatSummaryDao = database.chatSummaryDao(),
                embeddingDao = database.embeddingDao(),
                transactionProvider = FakeTransactionProvider(),
                readRepairApplier = database.realReadRepairApplier(),
                messageFileDao = database.messageFileDao(),
            )
    }

    @Test
    @DisplayName("DOPG-D-08 — softDeleteMessage delegates to MessageDao.softDeleteById")
    fun dopgD08_softDeleteDelegatesToDao() =
        runTest {
            val chatId = ChatId("chat-soft-1")
            val messageId = MessageId("msg-soft-1")
            seedChat(chatId)
            messageDaos.dao.upsert(
                MessageEntity(id = messageId, chatId = chatId, content = "to delete", role = Role.USER),
            )

            repository.softDeleteMessage(messageId)

            // The row is soft-deleted: gone from the active (deleted = false) query, still stored.
            assertEquals(null, messageDaos.query.getMessageById(messageId))
            assertTrue(messageDaos.query.getAllIds().contains(messageId))
            assertEquals(1, syncTrigger.triggerCalls)
        }

    @Test
    @DisplayName("DOPG-D-09 — soft-deleted message excluded from getMessagesForChat results")
    fun dopgD09_softDeletedExcludedFromActiveQuery() =
        runTest {
            val chatId = ChatId("chat-soft-1")
            val deletedId = MessageId("msg-soft-2")
            val activeId = MessageId("msg-soft-3")
            seedChat(chatId)
            messageDaos.dao.upsert(
                MessageEntity(id = deletedId, chatId = chatId, content = "will delete", role = Role.USER, createdAt = 1L),
            )
            messageDaos.dao.upsert(
                MessageEntity(id = activeId, chatId = chatId, content = "still visible", role = Role.USER, createdAt = 2L),
            )

            val beforeResult = repository.getMessagesForChat(chatId)
            repository.softDeleteMessage(deletedId)
            val afterResult = repository.getMessagesForChat(chatId)

            assertEquals(2, beforeResult.size)
            assertEquals(1, afterResult.size)
            assertEquals(activeId, afterResult.single().id)
            assert(afterResult.none { it.id == deletedId })
        }

    private suspend fun seedChat(chatId: ChatId) {
        database.chatDao().upsert(
            ChatEntity(
                id = chatId,
                name = "chat-$chatId",
                created = Date(0L),
                lastModified = Date(0L),
                pinned = false,
            ),
        )
    }
}
