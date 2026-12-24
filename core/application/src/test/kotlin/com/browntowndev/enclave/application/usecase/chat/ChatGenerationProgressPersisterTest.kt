package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ChatGenerationProgressPersisterTest {
    @Test
    fun `applyState does not persist partial progress before terminal state`() =
        runTest {
            val chatRepository = FakeChatPort()
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("hello", ModelType.FAST))
            session.applyState(MessageGenerationState.GeneratingText(" world", ModelType.FAST))
            session.applyState(MessageGenerationState.GeneratingText("!", ModelType.FAST))

            assertTrue(
                chatRepository.persistAllMessageDataCalls.none {
                    it.messageId == MessageId("assistant")
                },
            )
        }

    @Test
    fun `applyState persists web search sources immediately when attached`() =
        runTest {
            val chatRepository = FakeChatPort()
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )
            val sources =
                listOf(
                    WebSearchSource(
                        messageId = MessageId("assistant"),
                        title = "Source",
                        url = "https://example.com",
                        content = "snippet",
                    ),
                )

            session.applyState(
                MessageGenerationState.WebSearchSourcesAttached(sources, ModelType.FAST),
            )

            assertEquals(
                listOf(MessageId("assistant") to sources),
                chatRepository.persistWebSearchSourcesCalls,
            )
            assertTrue(chatRepository.persistAllMessageDataCalls.isEmpty())
        }

    @Test
    fun `applyState always persists terminal state with complete content`() =
        runTest {
            val chatRepository = FakeChatPort()
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("final answer", ModelType.FAST))
            session.applyState(MessageGenerationState.Finished(ModelType.FAST))

            val persisted = chatRepository.persistAllMessageDataCalls.single()
            assertEquals("final answer", persisted.content)
            assertEquals(MessageState.COMPLETE, persisted.messageState)
        }

    @Test
    fun `flush with cancelled partial progress does not persist truncated content`() =
        runTest {
            val chatRepository = FakeChatPort()
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("truncated", ModelType.FAST))
            session.flush(markIncompleteAsCancelled = true)

            assertEquals(1, chatRepository.persistAllMessageDataCalls.size)
            assertEquals(
                MessageId("assistant"),
                chatRepository.persistAllMessageDataCalls.single().messageId,
            )
        }

    @Test
    fun `flush without cancellation does not persist incomplete progress`() =
        runTest {
            val chatRepository = FakeChatPort()
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("still streaming", ModelType.FAST))
            session.flush(markIncompleteAsCancelled = false)

            assertTrue(chatRepository.persistAllMessageDataCalls.isEmpty())
        }

    @Test
    fun `applyState marks completed but not saved when terminal persist fails`() =
        runTest {
            val chatRepository =
                FakeChatPort().apply { persistAllMessageDataFailure = IllegalStateException("db write failed") }
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),
                ).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("hello", ModelType.FAST))
            val accumulated = session.applyState(MessageGenerationState.Finished(ModelType.FAST))

            val snapshot = accumulated.messages.getValue(MessageId("assistant"))
            assertTrue(snapshot.completedButNotSaved)
            assertTrue(snapshot.isComplete)
            assertEquals("hello", snapshot.content)
        }

    @Test
    fun `failed turn persist failure does not mark completed but not saved`() =
        runTest {
            val chatRepository =
                FakeChatPort().apply { persistAllMessageDataFailure = IllegalStateException("db write failed") }
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),
                ).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("partial", ModelType.FAST))
            val accumulated =
                session.applyState(
                    MessageGenerationState.Failed(IllegalStateException("provider failed"), ModelType.FAST),
                )

            val snapshot = accumulated.messages.getValue(MessageId("assistant"))
            assertFalse(snapshot.completedButNotSaved)
            assertTrue(snapshot.failureErrorCategory != null)
            assertTrue(snapshot.isComplete)
        }

    @Test
    fun `cancelled flush persist failure does not mark completed but not saved`() =
        runTest {
            val chatRepository =
                FakeChatPort().apply { persistAllMessageDataFailure = IllegalStateException("db write failed") }
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),
                ).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("truncated", ModelType.FAST))
            session.flush(markIncompleteAsCancelled = true)

            val snapshot = session.accumulatedMessages().messages.getValue(MessageId("assistant"))
            assertFalse(snapshot.completedButNotSaved)
            assertTrue(snapshot.isComplete)
        }

    @Test
    fun `applyState propagates Error unchanged when terminal persist fails with Error`() =
        runTest {
            val error = AssertionError("db write boom")
            val chatRepository =
                FakeChatPort().apply { persistAllMessageDataFailure = error }
            val session =
                ChatGenerationProgressPersister(
                    chatRepository = chatRepository,
                    messageRepository = FakeMessagePort(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    clock = SystemClock(),
                ).startSession(
                    mode = Mode.DEFAULT,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    assistantMessageId = MessageId("assistant"),
                )

            session.applyState(MessageGenerationState.GeneratingText("hello", ModelType.FAST))
            val thrown =
                assertThrows<AssertionError> {
                    session.applyState(MessageGenerationState.Finished(ModelType.FAST))
                }
            assertSame(error, thrown)
        }

}
