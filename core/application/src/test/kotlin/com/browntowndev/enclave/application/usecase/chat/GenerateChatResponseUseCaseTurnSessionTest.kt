package com.browntowndev.enclave.application.usecase.chat

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatInferenceExecutorPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.application.usecase.FakeInferenceLockManager
import com.browntowndev.enclave.application.usecase.FakePipelineExecutor
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SNAPSHOT_COALESCE_WINDOW_MS
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * In-process driver parity with the service driver (ENC-1194 slice C):
 * the same event script yields the same settled outcome through
 * [GenerateChatResponseUseCase] as through `ChatInferenceService`.
 */
class GenerateChatResponseUseCaseTurnSessionTest {
    private val userMessageId = MessageId("user")
    private val assistantMessageId = MessageId("assistant")
    private val chatId = ChatId("chat")
    private val key = ActiveChatTurnKey(chatId, assistantMessageId)

    @Test
    fun `E1 in-process driver settles Finished and persists the streamed content`() =
        runTest {
            val harness =
                Harness(
                    executorFlow =
                        flow {
                            emit(MessageGenerationState.GeneratingText("final chunk", ModelType.DEFAULT))
                            emit(MessageGenerationState.Finished(ModelType.DEFAULT))
                        },
                )

            val emissions = harness.useCase.invokeFast(userMessageId, assistantMessageId, chatId).toList()

            assertEquals(
                TurnPhase.Terminal(TurnOutcome.Finished),
                harness.capturedSession().phaseFor(assistantMessageId),
            )
            val persisted = harness.chatPort.persistTurnMessagesCalls.flatten().single()
            assertEquals(assistantMessageId, persisted.messageId)
            assertEquals("final chunk", persisted.content)
            assertTrue(persisted.isComplete)
            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertTrue(finalSnapshot.isComplete)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertEquals(finalSnapshot, harness.snapshotPort.publishes.last().second.messages.getValue(assistantMessageId))
        }

    @Test
    fun `E2 in-process driver stream ending without a terminal settles Failed StreamEndedWithoutTerminal`() =
        runTest {
            val harness =
                Harness(
                    executorFlow =
                        flow {
                            emit(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
                            // Stream completes with no Finished/Failed event.
                        },
                )

            val emissions = harness.useCase.invokeFast(userMessageId, assistantMessageId, chatId).toList()

            assertEquals(
                TurnPhase.Terminal(
                    TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal),
                ),
                harness.capturedSession().phaseFor(assistantMessageId),
            )
            val persisted = harness.chatPort.persistTurnMessagesCalls.flatten().single()
            assertEquals("partial", persisted.content)
            assertTrue(persisted.isComplete)
            val finalSnapshot = emissions.last().messages.getValue(assistantMessageId)
            assertTrue(finalSnapshot.isComplete)
            assertFalse(finalSnapshot.completedButNotSaved)
            assertEquals("partial", finalSnapshot.content)
        }

    @Test
    fun `streaming cell emits active generating snapshots before the terminal`() =
        runTest {
            val clock = TestClock()
            val harness =
                Harness(
                    executorFlow =
                        flow {
                            // Move past the publish-coalescing window (opened
                            // by the start publish) so the live "hel" snapshot
                            // publishes; the rapid "lo" delta then coalesces
                            // into the terminal publish.
                            clock.advanceTime(SNAPSHOT_COALESCE_WINDOW_MS)
                            emit(MessageGenerationState.GeneratingText("hel", ModelType.DEFAULT))
                            emit(MessageGenerationState.GeneratingText("lo", ModelType.DEFAULT))
                            emit(MessageGenerationState.Finished(ModelType.DEFAULT))
                        },
                    clock = clock,
                )

            val emissions = harness.useCase.invokeFast(userMessageId, assistantMessageId, chatId).toList()

            val streaming = emissions.first().messages.getValue(assistantMessageId)
            assertEquals(MessageState.GENERATING, streaming.messageState)
            assertFalse(streaming.isComplete)
            assertEquals("hel", streaming.content)
            val last = emissions.last().messages.getValue(assistantMessageId)
            assertTrue(last.isComplete)
            assertEquals("hello", last.content)
            // Session start publish is first. Live publishes mirror emissions,
            // but the rapid "lo" emission coalesces at the publish side, so
            // exactly the first live emission and the terminal emission
            // publish — the terminal still carries the full "hello".
            assertEquals(
                listOf(emissions.first(), emissions.last()),
                harness.snapshotPort.publishes.drop(1).map { it.second },
            )
        }

    private fun GenerateChatResponseUseCase.invokeFast(
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
    ) =
        invoke(
            prompt = "hello",
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
            chatId = chatId,
            responseMode = ChatResponseMode.Default,
            backgroundInferenceEnabled = false,
        )

    /** Wires the use case to fakes and captures the registered session at first publish. */
    private inner class Harness(
        executorFlow: Flow<MessageGenerationState>,
        clock: Clock = TestClock(),
    ) {
        val chatPort = FakeChatPort()
        val snapshotPort = CapturingSnapshotPort()
        private val registry = TurnSessionRegistry()

        val useCase: GenerateChatResponseUseCase

        init {
            snapshotPort.registry = registry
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
            val embeddingEngine = FakeEmbeddingEngine()
            val extractedUrlTracker = FakeExtractedUrlTracker()
            val factory =
                TurnSessionFactory(
                    chatPort = chatPort,
                    snapshotPort = snapshotPort,
                    clock = clock,
                    embeddingEngine = embeddingEngine,
                    messagePort = messageRepository,
                    extractedUrlTracker = extractedUrlTracker,
                )
            useCase =
                GenerateChatResponseUseCase(
                    pipelineExecutor = FakePipelineExecutor(),
                    chatRepository = chatPort,
                    messageRepository = messageRepository,
                    activeModelProvider = FakeActiveModelProvider(),
                    extractedUrlTracker = extractedUrlTracker,
                    chatInferenceExecutor = FakeChatInferenceExecutorPort().apply { flow = executorFlow },
                    embeddingEngine = embeddingEngine,
                    activeChatTurnSnapshotPort = snapshotPort,
                    inferenceLockManager = FakeInferenceLockManager(),
                    clock = clock,
                    ioDispatcher = Dispatchers.IO,
                    defaultDispatcher = Dispatchers.Default,
                    turnSessionFactory = factory,
                    turnSessionRegistry = registry,
                )
        }

        fun capturedSession(): TurnSession =
            snapshotPort.capturedSession
                ?: error("session was never registered; publishes=${snapshotPort.delegate.publishes}")
    }

    /** Delegates to [FakeActiveChatTurnSnapshotPort] while capturing the live session at first publish. */
    private class CapturingSnapshotPort : ActiveChatTurnSnapshotPort {
        val delegate = FakeActiveChatTurnSnapshotPort()
        var registry: TurnSessionRegistry? = null
        var capturedSession: TurnSession? = null

        val publishes: List<Pair<ActiveChatTurnKey, AccumulatedMessages>>
            get() = delegate.publishes

        override fun observe(key: ActiveChatTurnKey) = delegate.observe(key)

        override suspend fun publish(
            key: ActiveChatTurnKey,
            snapshot: AccumulatedMessages,
        ) {
            if (capturedSession == null) {
                capturedSession = registry?.sessionFor(key)
            }
            delegate.publish(key, snapshot)
        }

        override suspend fun markWebSearchSourcesExtracted(
            key: ActiveChatTurnKey,
            urls: List<String>,
        ) = delegate.markWebSearchSourcesExtracted(key, urls)

        override suspend fun attachMedia(
            key: ActiveChatTurnKey,
            assistantMessageId: MessageId,
            mediaUris: List<String>,
            mediaIds: List<String>,
            mediaTypes: List<String>,
            prompts: List<String>,
        ) = delegate.attachMedia(key, assistantMessageId, mediaUris, mediaIds, mediaTypes, prompts)


        override suspend fun clear(key: ActiveChatTurnKey) = delegate.clear(key)

        override suspend fun getSnapshot(key: ActiveChatTurnKey) = delegate.getSnapshot(key)
    }
}
