package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.ExtractedUrlTrackerPort
import com.browntowndev.enclave.application.usecase.FakeInferenceLockManager
import com.browntowndev.enclave.application.usecase.FakePipelineExecutor
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatInferenceExecutorPort
import com.browntowndev.enclave.core.testing.FakeChatPort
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
            val chatRepository = FakeChatPort().apply { persistAllMessageDataFailure = IllegalStateException("db write failed") }
            val snapshotPort = RecordingActiveChatTurnSnapshotPort()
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
            assertTrue(chatRepository.persistAllMessageDataCalls.any { it.messageId == assistantMessageId })
            assertTrue(
                snapshotPort.published.last().second.messages.getValue(assistantMessageId).completedButNotSaved,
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
                    snapshotPort = RecordingActiveChatTurnSnapshotPort(),
                )

            val emissions = useCase.invokeFast().toList()

            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertTrue(finalSnapshot.isComplete)
            assertEquals("final chunk", finalSnapshot.content)
            assertTrue(
                chatRepository.persistAllMessageDataCalls.any {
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
                    snapshotPort = RecordingActiveChatTurnSnapshotPort(),
                )

            val emissions = useCase.invokeFast().toList()

            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertTrue(finalSnapshot.isComplete)
            assertTrue(
                chatRepository.persistAllMessageDataCalls.any {
                    it.messageId == assistantMessageId && it.content == "final chunk"
                },
            )
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `cancellation during persist propagates unchanged`() =
        runTest {
            val chatRepository = FakeChatPort().apply { persistAllMessageDataFailure = CancellationException("cancelled") }
            val useCase =
                createUseCase(
                    chatRepository = chatRepository,
                    snapshotPort = RecordingActiveChatTurnSnapshotPort(),
                )

            val deferred = async { useCase.invokeFast().toList() }
            deferred.join()

            assertTrue(deferred.isCancelled)
            assertTrue(deferred.getCompletionExceptionOrNull() is CancellationException)
        }

    private fun GenerateChatResponseUseCase.invokeFast() =
        invoke(
            prompt = "hello",
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
            chatId = chatId,
            responseMode = ChatResponseMode.Fast,
            backgroundInferenceEnabled = false,
        )

    private fun createUseCase(
        chatRepository: ChatPort,
        snapshotPort: ActiveChatTurnSnapshotPort,
        embeddingEngine: FakeEmbeddingEngine = FakeEmbeddingEngine(),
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
                flow =
                    flow {
                        emit(MessageGenerationState.GeneratingText("final chunk", ModelType.FAST))
                        emit(MessageGenerationState.Finished(ModelType.FAST))
                    }
            }
        return GenerateChatResponseUseCase(
            pipelineExecutor = FakePipelineExecutor(),
            chatRepository = chatRepository,
            messageRepository = messageRepository,
            activeModelProvider = FakeActiveModelProvider(),
            extractedUrlTracker = noOpExtractedUrlTracker(),
            chatInferenceExecutor = chatInferenceExecutor,
            embeddingEngine = embeddingEngine,
            activeChatTurnSnapshotPort = snapshotPort,
            inferenceLockManager = FakeInferenceLockManager(),
        )
    }

    private fun noOpExtractedUrlTracker(): ExtractedUrlTrackerPort =
        object : ExtractedUrlTrackerPort {
            override val urls: Set<String> get() = emptySet()

            override fun add(url: String) = Unit

            override fun clear() = Unit
        }

    private class RecordingActiveChatTurnSnapshotPort : ActiveChatTurnSnapshotPort {
        val published = mutableListOf<Pair<ActiveChatTurnKey, AccumulatedMessages>>()

        override fun observe(key: ActiveChatTurnKey): Flow<AccumulatedMessages?> = flowOf(null)

        override suspend fun publish(
            key: ActiveChatTurnKey,
            snapshot: AccumulatedMessages,
        ) {
            published += key to snapshot
        }

        override suspend fun markWebSearchSourcesExtracted(
            key: ActiveChatTurnKey,
            urls: List<String>,
        ) = Unit

        override suspend fun acknowledgeHandoff(key: ActiveChatTurnKey) = Unit

        override suspend fun attachArtifact(
            key: ActiveChatTurnKey,
            assistantMessageId: MessageId,
            artifact: com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest,
        ) = Unit

        override suspend fun attachMedia(
            key: ActiveChatTurnKey,
            assistantMessageId: MessageId,
            mediaUris: List<String>,
            mediaIds: List<String>,
            mediaTypes: List<String>,
            prompts: List<String>,
        ) = Unit

        override suspend fun clear(key: ActiveChatTurnKey) = Unit

        override suspend fun getSnapshot(key: ActiveChatTurnKey): AccumulatedMessages? = null
    }
}
