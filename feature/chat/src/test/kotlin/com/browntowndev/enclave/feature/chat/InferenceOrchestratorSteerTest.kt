package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.feature.chat.delegates.SendMessageRequest

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.application.usecase.chat.MessagePortSteerHandoffWriter
import com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase
import com.browntowndev.enclave.application.usecase.chat.consumePendingAtBoundary
import com.browntowndev.enclave.application.usecase.chat.consumedSteers
import com.browntowndev.enclave.application.usecase.chat.degradedHandoffs
import com.browntowndev.enclave.application.usecase.chat.pendingDegradedHandoffs
import com.browntowndev.enclave.application.usecase.chat.submitSteer
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.chat.UserPromptResult
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceOrchestratorSteerTest {
    private val dispatcher = StandardTestDispatcher()

    @RegisterExtension
    @JvmField
    val mainDispatcherRule = MainDispatcherRule(dispatcher)

    @Test
    fun `send during a live turn submits the steer and does not cancel or start a turn`() = runTest(dispatcher) {
        val harness = liveTurn()
        var cleared = false
        send(harness, "steer this", emptyList()) { cleared = true }
        advanceUntilIdle()
        assertEquals(0, harness.cancel.callCount)
        assertTrue(harness.chatUseCases.submitPromptUseCase.calls.isEmpty())
        assertTrue(harness.chatUseCases.generateChatResponseUseCase.calls.isEmpty())
        assertEquals("steer this", harness.port.pending().single().verbatim)
        assertTrue(cleared)
    }

    @Test
    fun `second send while a steer is pending submits behind it and clears the draft`() = runTest(dispatcher) {
        val harness = liveTurn()
        var firstCleared = false
        send(harness, "first steer", emptyList()) { firstCleared = true }
        advanceUntilIdle()
        assertTrue(firstCleared)
        assertEquals("first steer", harness.port.pending().single().verbatim)
        var secondCleared = false
        send(harness, "second steer", emptyList()) { secondCleared = true }
        advanceUntilIdle()
        // ENC-1355: the queue accepts the second steer behind the first, so
        // the draft clears and both steers wait FIFO for the live turn.
        assertTrue(secondCleared)
        assertEquals(listOf("first steer", "second steer"), harness.port.pending().map { it.verbatim })
        assertEquals(0, harness.cancel.callCount)
        assertTrue(harness.chatUseCases.submitPromptUseCase.calls.isEmpty())
        assertTrue(harness.chatUseCases.generateChatResponseUseCase.calls.isEmpty())
    }

    @Test
    fun `attachments during a live turn stay in the draft and do not cancel`() = runTest(dispatcher) {
        val harness = liveTurn()
        var cleared = false
        send(harness, "with a photo", listOf("content://photo")) { cleared = true }
        advanceUntilIdle()
        assertEquals(0, harness.cancel.callCount)
        assertTrue(harness.chatUseCases.submitPromptUseCase.calls.isEmpty())
        assertTrue(harness.port.pending().isEmpty())
        assertFalse(cleared)
    }

    @Test
    fun `send during startup leaves the first turn running and keeps the draft`() = runTest(dispatcher) {
        val harness = idleOrchestrator()
        harness.chatUseCases.generateChatResponseUseCase.flow = flow<AccumulatedMessages> { suspendCancellableCoroutine { } }
        send(harness, "hello", emptyList()) { }
        runCurrent()
        var cleared = false
        send(harness, "steer this", emptyList()) { cleared = true }
        advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
        runCurrent()
        assertEquals(1, harness.chatUseCases.submitPromptUseCase.calls.size)
        assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)
        assertEquals(0, harness.cancel.callCount)
        assertTrue(harness.port.pending().isEmpty())
        assertFalse(cleared)
        harness.orchestrator.cancelInference(this)
    }

    @Test
    fun `a registered session that is not active starts a normal turn`() = runTest(dispatcher) {
        val harness = idleOrchestrator(startSession = true, activate = false)
        send(harness, "next", emptyList()) { }
        advanceUntilIdle()
        assertEquals(1, harness.chatUseCases.submitPromptUseCase.calls.size)
        assertTrue(harness.port.pending().isEmpty())
        assertEquals(0, harness.cancel.callCount)
    }

    @Test
    fun `settle with a pending steer starts the next turn once for the persisted plain message`() = runTest(dispatcher) {
        val harness = idleOrchestrator()
        harness.registry.runRegistered(harness.session) {
            applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            submitSteer("steer this")
        }
        val handoff = harness.session.degradedHandoffs().single()
        harness.prepareSendForChat()
        send(harness, "hello", emptyList()) { }
        advanceUntilIdle()
        val calls = harness.chatUseCases.generateChatResponseUseCase.calls
        assertEquals(2, calls.size)
        assertEquals("hello", calls[0].prompt)
        assertEquals("steer this", calls[1].prompt)
        assertEquals(handoff.userMessageId, calls[1].userMessageId)
        assertFalse(calls[1].prompt.contains(SteeringEnvelope.MARKER))
        assertEquals(1, harness.chatUseCases.submitPromptUseCase.calls.size)
        assertEquals(listOf(calls[1].assistantMessageId), harness.chatUseCases.createAssistantPlaceholderUseCase.calls)
        assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())
    }

    @Test
    fun `a steer consumed before settle starts no follow-up turn`() = runTest(dispatcher) {
        val harness = idleOrchestrator()
        harness.registry.runRegistered(harness.session) {
            applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            submitSteer("in flight")
            consumePendingAtBoundary()
        }
        harness.prepareSendForChat()
        send(harness, "hello", emptyList()) { }
        advanceUntilIdle()
        assertEquals(1, harness.session.consumedSteers().size)
        assertTrue(harness.session.degradedHandoffs().isEmpty())
        assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)
        assertTrue(harness.chatUseCases.createAssistantPlaceholderUseCase.calls.isEmpty())
        assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())
    }

    @Test
    fun `a failed follow-up start leaves the handoff pending and starts no turn`() = runTest(dispatcher) {
        val harness = idleOrchestrator()
        harness.registry.runRegistered(harness.session) {
            applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            submitSteer("steer this")
        }
        val handoff = harness.session.degradedHandoffs().single()
        harness.prepareSendForChat()
        harness.chatUseCases.createAssistantPlaceholderUseCase.failure = RuntimeException("db gone")
        send(harness, "hello", emptyList()) { }
        advanceUntilIdle()
        assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)
        assertEquals(listOf(handoff.id), harness.registry.pendingDegradedHandoffs(ChatId("chat")).map { it.id })
    }

    @Test
    fun `a superseded deferred handoff is acknowledged without starting a turn`() = runTest(dispatcher) {
        val harness = idleOrchestrator()
        harness.registry.runRegistered(harness.session) {
            applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            submitSteer("steer this")
        }
        val handoff = harness.session.degradedHandoffs().single()
        val degradedCreatedAt = harness.messagePort.messages().single().createdAt ?: 0L
        val laterUser =
            degradedUserMessage(handoff).copy(
                id = MessageId("later-user"),
                createdAt = degradedCreatedAt + 1_000L,
                updatedAt = degradedCreatedAt + 1_000L,
            )
        harness.messagePort.seed(harness.messagePort.messages() + laterUser)
        harness.prepareSendForChat()
        send(harness, "hello", emptyList()) { }
        advanceUntilIdle()
        assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)
        assertTrue(harness.chatUseCases.createAssistantPlaceholderUseCase.calls.isEmpty())
        assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())
    }

    // ENC-1265: process death left the steer pending with no registered
    // session. Chat-open reconcile degrades it once and the drain
    // auto-starts the follow-up turn once; a later chat open must not resend.
    @Test
    fun `chat open after process death degrades the orphan steer and auto-starts its follow-up once`() =
        runTest(dispatcher) {
            val harness = idleOrchestrator()
            val steerId = SteerId("steer-orphan")
            seedOrphanSteer(harness, steerId, "steer this")
            harness.prepareSendForChat()
            harness.orchestrator.adoptChatId(ChatId("other"))
            harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
            advanceUntilIdle()

            val calls = harness.chatUseCases.generateChatResponseUseCase.calls
            assertEquals(1, calls.size)
            assertEquals("steer this", calls[0].prompt)
            assertEquals(MessageId(steerId.value), calls[0].userMessageId)
            assertEquals(ChatId("chat"), calls[0].chatId)
            assertEquals(ChatResponseMode.Default, calls[0].responseMode)
            assertFalse(calls[0].backgroundInferenceEnabled)
            assertTrue(harness.chatUseCases.submitPromptUseCase.calls.isEmpty())
            assertEquals(listOf(calls[0].assistantMessageId), harness.chatUseCases.createAssistantPlaceholderUseCase.calls)
            val saved = harness.messagePort.messages()
            assertEquals(1, saved.size)
            assertEquals("steer this", saved.single().content.text)
            assertFalse(saved.single().content.text.contains(SteeringEnvelope.MARKER))
            assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())

            // The production placeholder stamps userCreatedAt + 1, so the
            // recovered candidate reads Stale on the next chat open.
            val plainCreatedAt = saved.single().createdAt ?: 0L
            harness.messagePort.seed(saved + followUpAssistantMessage(plainCreatedAt + 1_000L))
            harness.orchestrator.adoptChatId(ChatId("other"))
            harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
            advanceUntilIdle()

            assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)
            assertEquals(1, harness.chatUseCases.createAssistantPlaceholderUseCase.calls.size)
        }

    // ENC-1265 current-chat guard: navigation away before the chat-open
    // coroutine runs keeps the handoff pending; the next open starts it once.
    @Test
    fun `chat open drain stays pending while another chat is current and starts on a later open`() =
        runTest(dispatcher) {
            val harness = idleOrchestrator()
            val steerId = SteerId("steer-orphan")
            seedOrphanSteer(harness, steerId, "steer this")
            harness.prepareSendForChat()
            harness.orchestrator.adoptChatId(ChatId("other"))
            harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
            harness.orchestrator.adoptChatId(ChatId("other"))
            advanceUntilIdle()

            assertTrue(harness.chatUseCases.generateChatResponseUseCase.calls.isEmpty())
            assertEquals(listOf(steerId), harness.registry.pendingDegradedHandoffs(ChatId("chat")).map { it.id })
            assertEquals(1, harness.messagePort.messages().count { it.content.text == "steer this" })

            harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
            advanceUntilIdle()

            assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)
            assertEquals("steer this", harness.chatUseCases.generateChatResponseUseCase.calls.single().prompt)
            assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())
        }

    // ENC-1265: an already-saved degraded row whose follow-up already ran
    // (an assistant message exists after the plain message) recovers as a
    // candidate, reads Stale, and is acknowledged without resending.
    @Test
    fun `chat open acknowledges a superseded recovered handoff without resending`() =
        runTest(dispatcher) {
            val harness = idleOrchestrator()
            val steerId = SteerId("steer-old")
            val row =
                SteerRow(
                    id = steerId,
                    assistantMessageId = MessageId("assistant"),
                    chatId = ChatId("chat"),
                    phase = SteerPhase.PENDING,
                    verbatim = "old steer",
                    ordinal = SteerRowText.UNPLACED_ORDINAL,
                )
            assertTrue(harness.port.insertPending(row))
            assertTrue(harness.port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            MessagePortSteerHandoffWriter(harness.messagePort, SystemClock())
                .savePlainUserMessage(ChatId("chat"), steerId, "old steer")
            val plainCreatedAt = harness.messagePort.messages().single().createdAt ?: 0L
            harness.messagePort.seed(harness.messagePort.messages() + followUpAssistantMessage(plainCreatedAt + 1_000L))
            harness.prepareSendForChat()
            harness.orchestrator.adoptChatId(ChatId("other"))
            harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
            advanceUntilIdle()

            assertTrue(harness.chatUseCases.generateChatResponseUseCase.calls.isEmpty())
            assertTrue(harness.chatUseCases.createAssistantPlaceholderUseCase.calls.isEmpty())
            assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())
        }

    // ENC-1265 Fix1: a user send that starts a turn while the chat-open
    // drain is suspended in prepare must not be followed by a second
    // concurrent follow-up start. The handoff stays pending for that
    // turn's own settle drain.
    @Test
    fun `a user send started during the chat-open drain keeps the handoff for its own settle`() =
        runTest(dispatcher) {
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val harness = idleOrchestrator(gatedMessagesPort = GatedMessagesPort(FakeMessagePort(), entered, gate))
            val steerId = SteerId("steer-orphan")
            seedOrphanSteer(harness, steerId, "steer this")
            harness.prepareSendForChat()
            harness.chatUseCases.generateChatResponseUseCase.flow =
                flow<AccumulatedMessages> { suspendCancellableCoroutine { } }
            harness.orchestrator.adoptChatId(ChatId("other"))
            harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
            advanceUntilIdle()
            assertTrue(entered.isCompleted)

            send(harness, "hello", emptyList()) { }
            advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
            runCurrent()
            advanceUntilIdle()
            assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)

            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, harness.chatUseCases.generateChatResponseUseCase.calls.size)
            assertTrue(harness.chatUseCases.createAssistantPlaceholderUseCase.calls.isEmpty())
            assertEquals(listOf(steerId), harness.registry.pendingDegradedHandoffs(ChatId("chat")).map { it.id })
            harness.orchestrator.cancelInference(this)
        }

    // ENC-1265 Fix2: navigating away while the placeholder write is
    // suspended must not lose the steer. The placeholder exists, so the
    // follow-up starts and acknowledges even though the chat is no
    // longer current.
    @Test
    fun `navigating away during placeholder creation still starts the follow-up turn`() =
        runTest(dispatcher) {
            val harness = idleOrchestrator()
            val steerId = SteerId("steer-orphan")
            seedOrphanSteer(harness, steerId, "steer this")
            harness.prepareSendForChat()
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            harness.chatUseCases.createAssistantPlaceholderUseCase.entered = entered
            harness.chatUseCases.createAssistantPlaceholderUseCase.gate = gate
            harness.orchestrator.adoptChatId(ChatId("other"))
            harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
            advanceUntilIdle()
            assertTrue(entered.isCompleted)

            harness.orchestrator.adoptChatId(ChatId("other"))
            gate.complete(Unit)
            advanceUntilIdle()

            val calls = harness.chatUseCases.generateChatResponseUseCase.calls
            assertEquals(1, calls.size)
            assertEquals("steer this", calls.single().prompt)
            assertEquals(listOf(calls.single().assistantMessageId), harness.chatUseCases.createAssistantPlaceholderUseCase.calls)
            assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())
        }

    // ENC-1265 Fix8: a running turn for another chat must not defer this
    // chat's chat-open drain. Only a same-chat turn defers.
    @Test
    fun `a running turn for another chat does not defer this chat drain`() = runTest(dispatcher) {
        val harness = idleOrchestrator()
        val steerId = SteerId("steer-orphan")
        seedOrphanSteer(harness, steerId, "steer this")
        harness.prepareSendForChat()
        harness.chatUseCases.submitPromptUseCase.result =
            UserPromptResult(userMessageId = MessageId("user-other"), chatId = ChatId("other"), userMessageCreatedAtMillis = 100L)
        harness.chatUseCases.generateChatResponseUseCase.flow =
            flow<AccumulatedMessages> { suspendCancellableCoroutine { } }
        harness.orchestrator.adoptChatId(ChatId("other"))
        send(harness, "hello other", emptyList()) { }
        advanceTimeBy(ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
        runCurrent()
        advanceUntilIdle()
        assertEquals(ChatId("other"), harness.chatUseCases.generateChatResponseUseCase.calls.single().chatId)

        harness.orchestrator.syncActiveChatFromNavigation(ChatId("chat"))
        advanceUntilIdle()

        val calls = harness.chatUseCases.generateChatResponseUseCase.calls
        assertEquals(2, calls.size)
        assertEquals("steer this", calls[1].prompt)
        assertEquals(ChatId("chat"), calls[1].chatId)
        assertTrue(harness.registry.pendingDegradedHandoffs(ChatId("chat")).isEmpty())
        harness.orchestrator.cancelInference(this)
    }

    private suspend fun seedOrphanSteer(
        harness: LiveTurn,
        steerId: SteerId,
        verbatim: String,
    ) {
        assertTrue(
            harness.port.insertPending(
                SteerRow(
                    id = steerId,
                    assistantMessageId = MessageId("assistant"),
                    chatId = ChatId("chat"),
                    phase = SteerPhase.PENDING,
                    verbatim = verbatim,
                    ordinal = SteerRowText.UNPLACED_ORDINAL,
                ),
            ),
        )
    }

    private fun followUpAssistantMessage(createdAt: Long): Message =
        Message(
            id = MessageId("follow-up-assistant"),
            chatId = ChatId("chat"),
            content = Content(text = ""),
            role = Role.ASSISTANT,
            messageState = MessageState.PROCESSING,
            createdAt = createdAt,
            updatedAt = createdAt,
        )

    private suspend fun liveTurn(): LiveTurn = idleOrchestrator(startSession = true, activate = true)

    private suspend fun idleOrchestrator(
        startSession: Boolean = false,
        activate: Boolean = false,
        gatedMessagesPort: com.browntowndev.enclave.application.port.repository.MessagePort? = null,
    ): LiveTurn {
        val chatId = ChatId("chat")
        val port = FakeTurnSteerPort()
        val registry = TurnSessionRegistry()
        val messagePort = FakeMessagePort()
        val effectiveMessagePort = gatedMessagesPort ?: messagePort
        val factory = TurnSessionFactory(
            chatPort = FakeChatPort(),
            snapshotPort = FakeActiveChatTurnSnapshotPort(),
            clock = SystemClock(),
            embeddingEngine = FakeEmbeddingEngine(),
            messagePort = effectiveMessagePort,
            extractedUrlTracker = FakeExtractedUrlTracker(),
        )
        factory.steerPort = port
        val session = factory.start(
            mode = Mode.DEFAULT,
            key = ActiveChatTurnKey(chatId, MessageId("assistant")),
            userMessageId = MessageId("user"),
            primaryModelType = ModelType.DEFAULT,
        )
        if (startSession) {
            if (activate) session.start()
            registry.register(session)
        }
        val cancel = FakeCancelInferenceUseCase()
        val chatUseCases = FakeChatUseCases()
        val settings = FakeChatSettingsUseCases()
        val orchestrator = InferenceOrchestrator(
            chatUseCases = chatUseCases,
            settingsUseCases = settings,
            cancelInferenceUseCase = cancel,
            activeChatTurnSnapshotUseCase = ActiveChatTurnSnapshotUseCase(FakeActiveChatTurnSnapshotPort()),
            requestTurnCancelUseCase = com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(registry),
            reconcileDeadTurnsUseCase = com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
                FakeChatPort(),
                registry,
                port,
                com.browntowndev.enclave.application.usecase.chat.MessagePortSteerHandoffWriter(effectiveMessagePort, SystemClock()),
            ),
            errorHandler = FakeViewModelErrorHandler(),
            savedStateHandle = SavedStateHandle(),
            stopPipelineUseCase = StopPipelineUseCase(FakePipelineExecutorPort()),
            applicationScope = CoroutineScope(SupervisorJob() + dispatcher),
            steerComposer = SteerComposerUseCase(registry, effectiveMessagePort),
        )
        orchestrator.adoptChatId(chatId)
        return LiveTurn(orchestrator, chatUseCases, cancel, port, registry, session, settings, messagePort)
    }

    private fun degradedUserMessage(handoff: DegradedSteerHandoff): Message =
        Message(
            id = handoff.userMessageId,
            chatId = ChatId("chat"),
            content = Content(text = handoff.plainUserText),
            role = Role.USER,
            messageState = MessageState.COMPLETE,
            createdAt = 200L,
            updatedAt = 200L,
        )

    private fun LiveTurn.prepareSendForChat() {
        chatUseCases.submitPromptUseCase.result =
            UserPromptResult(userMessageId = MessageId("user-1"), chatId = ChatId("chat"), userMessageCreatedAtMillis = 100L)
        settings.preferences.getSettings.flow =
            MutableStateFlow(SettingsData(backgroundInferenceEnabled = false))
    }

    private fun CoroutineScope.send(
        harness: LiveTurn,
        input: String,
        images: List<String>,
        onCleared: () -> Unit,
    ) {
        launch {
            harness.orchestrator.sendMessage(
                scope = this,
                request =
                    SendMessageRequest(
                        input = input,
                        responseMode = ChatResponseMode.Default,
                        selectedImageUris = images,
                        fileAttachments = emptyList(),
                        initialChatId = null,
                    ),
                onInputCleared = onCleared,
            )
        }
    }
}

/** Gates `getMessagesForChat` so a test can suspend the drain inside prepare (ENC-1265 Fix1). */
private class GatedMessagesPort(
    private val delegate: FakeMessagePort,
    private val entered: CompletableDeferred<Unit>,
    private val gate: CompletableDeferred<Unit>,
) : com.browntowndev.enclave.application.port.repository.MessagePort by delegate {
    override suspend fun getMessagesForChat(chatId: ChatId): List<Message> {
        entered.complete(Unit)
        gate.await()
        return delegate.getMessagesForChat(chatId)
    }
}

private data class LiveTurn(
    val orchestrator: InferenceOrchestrator,
    val chatUseCases: FakeChatUseCases,
    val cancel: FakeCancelInferenceUseCase,
    val port: FakeTurnSteerPort,
    val registry: TurnSessionRegistry,
    val session: TurnSession,
    val settings: FakeChatSettingsUseCases,
    val messagePort: FakeMessagePort,
)
