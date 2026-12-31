package com.browntowndev.enclave.application.usecase.share

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.domain.model.share.SharedMedia
import com.browntowndev.enclave.domain.model.share.SharedMessage
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ImportSharedChatUseCaseTest {
    private lateinit var chatRepository: FakeChatPort
    private lateinit var messageRepository: FakeMessagePort
    private lateinit var useCase: ImportSharedChatUseCase

    @BeforeEach
    fun setUp() {
        chatRepository = FakeChatPort()
        messageRepository = FakeMessagePort()
        useCase = ImportSharedChatUseCase(chatRepository, messageRepository, clock = SystemClock())
    }

    @Test
    fun `creates new chat and leaves existing chat untouched when payload sourceChatId names a local chat`() =
        runTest {
            val sourceChatId = ChatId("original-chat")
            val newChatId = ChatId("new-chat")
            chatRepository.createChatResultOverride = newChatId
            val existingMessage =
                Message(id = MessageId("m1"), chatId = sourceChatId, role = Role.USER, content = Content(text = "hi"))
            messageRepository.seed(listOf(existingMessage))

            val sharedChat = sharedChat(sourceChatId = sourceChatId.value)

            val result = useCase(sharedChat)

            assertEquals(newChatId, result)
            assertEquals(1, chatRepository.chats().size)
            assertEquals(listOf(existingMessage), messageRepository.messages().filter { it.chatId == sourceChatId })
            assertEquals(newChatId, messageRepository.messages().single { it.id != existingMessage.id }.chatId)
        }

    @Test
    fun `creates new chat when sourceChatId is null`() =
        runTest {
            val newChatId = ChatId("new-chat")
            chatRepository.createChatResultOverride = newChatId

            val sharedChat = sharedChat(sourceChatId = null)

            val result = useCase(sharedChat)

            assertEquals(newChatId, result)
            assertEquals(1, chatRepository.chats().size)
        }

    @Test
    fun `creates new chat when sourceChatId set but no local messages`() =
        runTest {
            val sourceChatId = ChatId("original-chat")
            val newChatId = ChatId("new-chat")
            chatRepository.createChatResultOverride = newChatId

            val sharedChat = sharedChat(sourceChatId = sourceChatId.value)

            val result = useCase(sharedChat)

            assertEquals(newChatId, result)
            assertEquals(1, chatRepository.chats().size)
        }

    @Test
    fun `saves all shared messages when creating new chat`() =
        runTest {
            val newChatId = ChatId("new-chat")
            chatRepository.createChatResultOverride = newChatId

            val sharedChat =
                SharedChat(
                    id = "share-1",
                    messages =
                        listOf(
                            SharedMessage(role = "user", content = "Hello", timestamp = 100L),
                            SharedMessage(role = "assistant", content = "Hi there", timestamp = 200L),
                        ),
                    createdAt = 0,
                    expiresAt = 0,
                    shareUrl = "",
                )

            useCase(sharedChat)

            val savedMessages = messageRepository.messages()
            assertEquals(2, savedMessages.size)
            assertEquals(Role.USER, savedMessages[0].role)
            assertEquals("Hello", savedMessages[0].content.text)
            assertEquals(100L, savedMessages[0].createdAt)
            assertEquals(MessageState.COMPLETE, savedMessages[0].messageState)
            assertEquals(Role.ASSISTANT, savedMessages[1].role)
            assertEquals("Hi there", savedMessages[1].content.text)
            assertEquals(200L, savedMessages[1].createdAt)
        }

    @Test
    fun `saved messages have the new chatId`() =
        runTest {
            val newChatId = ChatId("new-chat")
            chatRepository.createChatResultOverride = newChatId

            val sharedChat =
                SharedChat(
                    id = "share-1",
                    messages = listOf(SharedMessage(role = "user", content = "Hello", timestamp = 0L)),
                    createdAt = 0,
                    expiresAt = 0,
                    shareUrl = "",
                )

            useCase(sharedChat)

            assertEquals(newChatId, messageRepository.messages().single().chatId)
        }

    @Test
    fun `imports only the text when shared media carries bytesB64`() =
        runTest {
            chatRepository.createChatResultOverride = ChatId("new")
            val sharedChat =
                SharedChat(
                    id = "share-1",
                    messages =
                        listOf(
                            SharedMessage(
                                role = "user",
                                content = "Hello",
                                timestamp = 0L,
                                attachedImageMediaIds = listOf("media-1"),
                            ),
                        ),
                    media =
                        listOf(
                            SharedMedia(
                                id = "media-1",
                                mediaType = "IMAGE",
                                bytesB64 = "AQID",
                                originalMime = "image/jpeg",
                            ),
                        ),
                    createdAt = 0,
                    expiresAt = 0,
                    shareUrl = "",
                )

            useCase(sharedChat)

            assertEquals("Hello", messageRepository.messages().single().content.text)
        }

    @Test
    fun `new chat is named Imported Chat`() =
        runTest {
            chatRepository.createChatResultOverride = ChatId("new")

            useCase(sharedChat(sourceChatId = null))

            assertEquals("Imported Chat", chatRepository.chats().single().name)
        }

    @Test
    fun `saves imported messages only under the new chat when payload sourceChatId names a local chat`() =
        runTest {
            val sourceChatId = ChatId("original-chat")
            val newChatId = ChatId("new-chat")
            chatRepository.createChatResultOverride = newChatId
            val existingMessage =
                Message(id = MessageId("m1"), chatId = sourceChatId, role = Role.USER, content = Content(text = "hi"))
            messageRepository.seed(listOf(existingMessage))

            useCase(sharedChat(sourceChatId = sourceChatId.value))

            assertEquals(2, messageRepository.messages().size)
            assertEquals(listOf(existingMessage), messageRepository.messages().filter { it.chatId == sourceChatId })
        }

    private fun sharedChat(sourceChatId: String? = null) =
        SharedChat(
            id = "share-1",
            messages = listOf(SharedMessage(role = "user", content = "Hello", timestamp = 0L)),
            createdAt = 0,
            expiresAt = 0,
            shareUrl = "",
            sourceChatId = sourceChatId,
        )
}
