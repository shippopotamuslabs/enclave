package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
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
import com.browntowndev.enclave.core.logging.NoOpLoggingPort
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
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.chat.UserPromptResult
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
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
    fun `second send while a steer is pending keeps the draft and starts no turn`() = runTest(dispatcher) {
        val harness = liveTurn()
        var firstCleared = false
        send(harness, "first steer", emptyList()) { firstCleared = true }
        advanceUntilIdle()
        assertTrue(firstCleared)
        assertEquals("first steer", harness.port.pending().single().verbatim)
        var secondCleared = false
        send(harness, "second steer", emptyList()) { secondCleared = true }
        advanceUntilIdle()
        // ENC-1267: the double-tap routes KeptDraft at the orchestrator, so
        // the draft stays and the first steer keeps the slot.
        assertFalse(secondCleared)
        assertEquals("first steer", harness.port.pending().single().verbatim)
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

    private suspend fun liveTurn(): LiveTurn = idleOrchestrator(startSession = true, activate = true)

    private suspend fun idleOrchestrator(
        startSession: Boolean = false,
        activate: Boolean = false,
    ): LiveTurn {
        val chatId = ChatId("chat")
        val port = FakeTurnSteerPort()
        val registry = TurnSessionRegistry()
        val messagePort = FakeMessagePort()
        val factory = TurnSessionFactory(
            chatPort = FakeChatPort(),
            snapshotPort = FakeActiveChatTurnSnapshotPort(),
            clock = SystemClock(),
            embeddingEngine = FakeEmbeddingEngine(),
            messagePort = messagePort,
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
                com.browntowndev.enclave.application.usecase.chat.MessagePortSteerHandoffWriter(messagePort, SystemClock()),
            ),
            errorHandler = FakeViewModelErrorHandler(),
            savedStateHandle = SavedStateHandle(),
            loggingPort = NoOpLoggingPort,
            stopPipelineUseCase = StopPipelineUseCase(FakePipelineExecutorPort()),
            applicationScope = CoroutineScope(SupervisorJob() + dispatcher),
            steerComposer = SteerComposerUseCase(registry, messagePort),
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
                input = input,
                responseMode = ChatResponseMode.Default,
                selectedImageUris = images,
                fileAttachments = emptyList(),
                initialChatId = null,
                onInputCleared = onCleared,
            )
        }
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
