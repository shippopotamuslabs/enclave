package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.util.Date

@ExtendWith(InMemoryEnclaveDatabaseExtension::class)
class ChatRepositoryDeleteChatCascadeTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var database: EnclaveDatabase
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private lateinit var transactionProvider: FakeTransactionProvider

    private lateinit var repository: ChatRepositoryImpl

    @BeforeEach
    fun setup() {
        database =
            currentInMemoryEnclaveDatabase()
        syncTrigger = RecordingCloudSyncTrigger()
        transactionProvider = FakeTransactionProvider()
        repository = database.chatRepositoryImpl(syncTrigger, transactionProvider)
    }

    @Test
    @DisplayName("deleteChat soft-deletes active messages before chat in a single transaction")
    fun deleteChat_cascadesMessageSoftDeleteInTransaction() =
        runTest {
            val chatId = ChatId("chat-cascade")
            database.chatDao().upsert(
                ChatEntity(
                    id = chatId,
                    name = "Cascade",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                ),
            )
            database.messageDao().upsert(
                MessageEntity(
                    id = MessageId("msg-cascade"),
                    chatId = chatId,
                    role = Role.USER,
                    messageState = MessageState.COMPLETE,
                    content = "hello",
                    createdAt = 1000L,
                ),
            )

            repository.deleteChat(chatId)

            // Final state: the chat and its messages are all soft-deleted
            // (the DAOs' active-row queries no longer return them), the cascade ran in
            // exactly one transaction, and sync was triggered exactly once.
            assertEquals(1, transactionProvider.runInTransactionCallCount)
            assertNull(database.chatDao().getChatById(chatId))
            assertTrue(database.messageDao().getMessagesByChatId(chatId).isEmpty())
            assertEquals(1, syncTrigger.triggerCalls)
        }
}
