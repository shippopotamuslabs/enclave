package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort
import com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase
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
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.ChatTurnTiming
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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

    private suspend fun liveTurn(): LiveTurn = idleOrchestrator(startSession = true, activate = true)

    private suspend fun idleOrchestrator(
        startSession: Boolean = false,
        activate: Boolean = false,
    ): LiveTurn {
        val chatId = ChatId("chat")
        val port = MemoryTurnSteerPort()
        val registry = TurnSessionRegistry()
        val factory = TurnSessionFactory(
            chatPort = FakeChatPort(),
            snapshotPort = FakeActiveChatTurnSnapshotPort(),
            clock = SystemClock(),
            embeddingEngine = FakeEmbeddingEngine(),
            messagePort = FakeMessagePort(),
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
        val orchestrator = InferenceOrchestrator(
            chatUseCases = chatUseCases,
            settingsUseCases = FakeChatSettingsUseCases(),
            cancelInferenceUseCase = cancel,
            activeChatTurnSnapshotUseCase = ActiveChatTurnSnapshotUseCase(FakeActiveChatTurnSnapshotPort()),
            requestTurnCancelUseCase = com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(registry),
            reconcileDeadTurnsUseCase = com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(FakeChatPort(), registry),
            errorHandler = FakeViewModelErrorHandler(),
            savedStateHandle = SavedStateHandle(),
            loggingPort = NoOpLoggingPort,
            stopPipelineUseCase = StopPipelineUseCase(FakePipelineExecutorPort()),
            applicationScope = CoroutineScope(SupervisorJob() + dispatcher),
            steerComposer = SteerComposerUseCase(registry),
        )
        orchestrator.adoptChatId(chatId)
        return LiveTurn(orchestrator, chatUseCases, cancel, port)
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
    val port: MemoryTurnSteerPort,
)
