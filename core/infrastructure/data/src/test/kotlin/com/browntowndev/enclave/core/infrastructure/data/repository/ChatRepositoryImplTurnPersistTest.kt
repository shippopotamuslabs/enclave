package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Date

@Tag("slow")
class ChatRepositoryImplTurnPersistTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var repository: ChatRepositoryImpl

    private val chatId = ChatId("chat-1")
    private val firstId = MessageId("a1")
    private val secondId = MessageId("a2")

    @BeforeEach
    fun setup() =
        runTest {
            database = FakeEnclaveDatabase()
            repository = database.chatRepositoryImpl(RecordingCloudSyncTrigger())

            database.chatDao().upsert(
                ChatEntity(id = chatId, name = "Chat", created = Date(), lastModified = Date(), pinned = false),
            )
            listOf(firstId, secondId).forEach { messageId ->
                database.messageDao().upsert(
                    MessageEntity(
                        id = messageId,
                        chatId = chatId,
                        role = Role.ASSISTANT,
                        messageState = MessageState.PROCESSING,
                        content = "",
                        createdAt = 1000L,
                    ),
                )
            }
        }

    @Test
    fun `persistTurnMessages writes the whole batch verbatim`() =
        runTest {
            repository.persistTurnMessages(
                listOf(
                    MessageSnapshot(
                        messageId = firstId,
                        modelType = ModelType.DEFAULT,
                        content = "one <tool_call>{\"name\":\"x\"}</tool_call>",
                        thinkingRaw = "",
                        isComplete = true,
                    ),
                    MessageSnapshot(
                        messageId = secondId,
                        modelType = ModelType.DEFAULT,
                        content = "two",
                        thinkingRaw = "",
                        isComplete = true,
                    ),
                ),
            )

            val messages = repository.getMessagesForChat(chatId).first().associateBy { it.id }
            assertEquals(MessageState.COMPLETE, messages.getValue(firstId).messageState)
            assertEquals("one <tool_call>{\"name\":\"x\"}</tool_call>", messages.getValue(firstId).content.text)
            assertEquals(MessageState.COMPLETE, messages.getValue(secondId).messageState)
            assertEquals("two", messages.getValue(secondId).content.text)
        }
}
