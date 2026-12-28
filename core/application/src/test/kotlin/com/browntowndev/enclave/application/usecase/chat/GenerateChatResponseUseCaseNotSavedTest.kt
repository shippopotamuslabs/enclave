package com.browntowndev.enclave.application.usecase.chat

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.usecase.FakeInferenceLockManager
import com.browntowndev.enclave.application.usecase.FakePipelineExecutor
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatInferenceExecutorPort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FatalTestError
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GenerateChatResponseUseCaseNotSavedTest {
    private val userMessageId = MessageId("user")
    private val assistantMessageId = MessageId("assistant")
    private val chatId = ChatId("chat")

    @Test
    fun `persist failure emits completed but not saved terminal snapshot`() =
        runTest {
            val chatRepository = FakeChatPort().apply { persistTurnMessagesFailure = IllegalStateException("db write failed") }
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    snapshotPort = snapshotPort,
                )

            val emissions = useCase.invokeFast().toList()

            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertTrue(finalSnapshot.completedButNotSaved)
            assertTrue(finalSnapshot.isComplete)
            assertEquals("final chunk", finalSnapshot.content)
            assertNull(finalSnapshot.failureErrorCategory)
            assertTrue(chatRepository.persistTurnMessagesCalls.flatten().any { it.messageId == assistantMessageId })
            assertTrue(
                snapshotPort.publishes.last().second.messages.getValue(assistantMessageId).completedButNotSaved,
            )
        }

    @Test
    fun `embedding only failure still saves messages and finishes normally`() =
        runTest {
            val chatRepository = FakeChatPort()
            val embeddingEngine = FakeEmbeddingEngine().apply { failure = IllegalStateException("embedding unavailable") }
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    embeddingEngine = embeddingEngine,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                )

            val emissions = useCase.invokeFast().toList()

            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertTrue(finalSnapshot.isComplete)
            assertEquals("final chunk", finalSnapshot.content)
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any {
                    it.messageId == assistantMessageId && it.content == "final chunk"
                },
            )
        }

    @Test
    fun `happy path saves messages without not-saved flag`() =
        runTest {
            val chatRepository = FakeChatPort()
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                )

            val emissions = useCase.invokeFast().toList()

            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertTrue(finalSnapshot.isComplete)
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any {
                    it.messageId == assistantMessageId && it.content == "final chunk"
                },
            )
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `cancellation during persist propagates unchanged`() =
        runTest {
            val chatRepository = FakeChatPort().apply { persistTurnMessagesFailure = CancellationException("cancelled") }
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                )

            val deferred = async { useCase.invokeFast().toList() }
            deferred.join()

            assertTrue(deferred.isCancelled)
            assertTrue(deferred.getCompletionExceptionOrNull() is CancellationException)
        }

    @Test
    fun `failed turn persist failure keeps failure semantics without not-saved flag`() =
        runTest {
            val chatRepository = FakeChatPort().apply { persistTurnMessagesFailure = IllegalStateException("db write failed") }
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    executorFlow =
                        flow {
                            emit(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
                            emit(
                                MessageGenerationState.Failed(
                                    IllegalStateException("provider failed"),
                                    ModelType.DEFAULT,
                                ),
                            )
                        },
                )

            val emissions = useCase.invokeFast().toList()

            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertTrue(finalSnapshot.failureErrorCategory != null)
            assertTrue(
                emissions.none { emission ->
                    emission.messages.values.any { it.completedButNotSaved }
                },
            )
        }

    @Test
    fun `snapshot reconciliation failure degrades and still persists`() =
        runTest {
            val chatRepository = FakeChatPort()
            val snapshotPort =
                FakeActiveChatTurnSnapshotPort().apply {
                    getSnapshotFailure = IllegalStateException("snapshot unavailable")
                }
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    snapshotPort = snapshotPort,
                )

            val emissions = useCase.invokeFast().toList()

            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertEquals("final chunk", finalSnapshot.content)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any {
                    it.messageId == assistantMessageId && it.content == "final chunk"
                },
            )
        }

    @Test
    fun `embedding Error degrades after commit instead of failing the finished turn`() =
        runTest {
            val chatRepository = FakeChatPort()
            val error = FatalTestError(9)
            val embeddingEngine = FakeEmbeddingEngine().apply { failure = error }
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    embeddingEngine = embeddingEngine,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                )

            // Session parity: the Finished settle already committed and
            // published before post-persist embedding runs, so the deferred
            // Error degrades in place (same as the service driver) instead
            // of propagating as a turn failure.
            val emissions = useCase.invokeFast().toList()
            assertFalse(
                emissions.last().messages.getValue(assistantMessageId).completedButNotSaved,
            )
            // The DB write already happened before embedding failed.
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any {
                    it.messageId == assistantMessageId && it.content == "final chunk"
                },
            )
        }

    private fun GenerateChatResponseUseCase.invokeFast() =
        invoke(
            prompt = "hello",
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
            chatId = chatId,
            responseMode = ChatResponseMode.Default,
            backgroundInferenceEnabled = false,
        )

    private fun createUseCase(
        chatRepository: ChatPort,
        snapshotPort: ActiveChatTurnSnapshotPort,
        embeddingEngine: FakeEmbeddingEngine = FakeEmbeddingEngine(),
        executorFlow: Flow<MessageGenerationState> =
            flow {
                emit(MessageGenerationState.GeneratingText("final chunk", ModelType.DEFAULT))
                emit(MessageGenerationState.Finished(ModelType.DEFAULT))
            },
    ): GenerateChatResponseUseCase {
        val messageRepository =
            FakeMessagePort(
                initial =
                    listOf(
                        Message(
                            id = userMessageId,
                            chatId = chatId,
                            content = Content(text = "hello"),
                            role = Role.USER,
                        ),
                    ),
            )
        val chatInferenceExecutor =
            FakeChatInferenceExecutorPort().apply {
                flow = executorFlow
            }
        val extractedUrlTracker = FakeExtractedUrlTracker()
        val clock = SystemClock()
        return GenerateChatResponseUseCase(
            pipelineExecutor = FakePipelineExecutor(),
            chatRepository = chatRepository,
            messageRepository = messageRepository,
            activeModelProvider = FakeActiveModelProvider(),
            extractedUrlTracker = extractedUrlTracker,
            chatInferenceExecutor = chatInferenceExecutor,
            embeddingEngine = embeddingEngine,
            activeChatTurnSnapshotPort = snapshotPort,
            inferenceLockManager = FakeInferenceLockManager(),
            clock = clock,
        ioDispatcher = Dispatchers.IO, defaultDispatcher = Dispatchers.Default,
            turnSessionFactory =
                TurnSessionFactory(
                    chatPort = chatRepository,
                    snapshotPort = snapshotPort,
                    clock = clock,
                    embeddingEngine = embeddingEngine,
                    messagePort = messageRepository,
                    extractedUrlTracker = extractedUrlTracker,
                ),
            turnSessionRegistry = TurnSessionRegistry(),
        )
    }

}
