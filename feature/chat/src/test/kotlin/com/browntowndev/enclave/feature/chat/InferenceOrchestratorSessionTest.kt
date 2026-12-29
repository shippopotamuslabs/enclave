package com.browntowndev.enclave.feature.chat


import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("InferenceOrchestrator session sync")
class InferenceOrchestratorSessionTest {
    private val turnSessionRegistry = com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry()
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var orchestrator: InferenceOrchestrator

    @BeforeEach
    fun setUp() {
        savedStateHandle = SavedStateHandle()
        val settingsUseCases = FakeChatSettingsUseCases()
        orchestrator =
            InferenceOrchestrator(
                chatUseCases = FakeChatUseCases(),
                settingsUseCases = settingsUseCases,
                cancelInferenceUseCase = FakeCancelInferenceUseCase(),
                activeChatTurnSnapshotUseCase = com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(FakeActiveChatTurnSnapshotPort()),
                requestTurnCancelUseCase = com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(turnSessionRegistry),
                reconcileDeadTurnsUseCase = com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
                    FakeChatPort(),
                    turnSessionRegistry,
                    com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort(),
                    com.browntowndev.enclave.application.usecase.chat.NoopSteerHandoffWriter,
                ),
                errorHandler = errorHandler,
                savedStateHandle = savedStateHandle,
                stopPipelineUseCase = com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
                applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )
    }

    @Test
    @DisplayName("SC-PERF-01 — syncActiveChatFromNavigation sets currentChatId to nav id")
    fun scPerf01_syncSetsCurrentChatId() {
        orchestrator.seedCurrentChatId(ChatId("chat-a"))

        orchestrator.syncActiveChatFromNavigation(ChatId("chat-b"))

        assertEquals(ChatId("chat-b"), orchestrator.currentChatId.value)
    }

    @Test
    @DisplayName("SC-PERF-02 — syncActiveChatFromNavigation does not overwrite SavedStateHandle chatId")
    fun scPerf02_syncDoesNotOverwriteSavedStateHandle() {
        savedStateHandle["chatId"] = "nav-owned-chat"

        orchestrator.syncActiveChatFromNavigation(ChatId("chat-b"))

        assertEquals("nav-owned-chat", savedStateHandle.get<String>("chatId"))
        assertEquals(ChatId("chat-b"), orchestrator.currentChatId.value)
    }



    @Test
    @DisplayName("SC-PERF-04 — stale orchestrator chat overridden by navigation sync")
    fun scPerf04_staleChatOverriddenByNavSync() {
        orchestrator.seedCurrentChatId(ChatId("chat-stale"))

        orchestrator.syncActiveChatFromNavigation(ChatId("chat-nav"))

        val resolved = orchestrator.currentChatId.value ?: ChatId("chat-nav")
        assertEquals(ChatId("chat-nav"), resolved)
    }

    @Test
    fun `ensurePersistedChatId creates and adopts once when no chat is active`() =
        kotlinx.coroutines.test.runTest {
            val first = orchestrator.ensurePersistedChatId()
            val second = orchestrator.ensurePersistedChatId()

            assertEquals(first, second)
            assertEquals(first, orchestrator.currentChatId.value)
            assertEquals(first.value, savedStateHandle.get<String>("chatId"))
        }

    @Test
    @DisplayName("SC-PERF-05 — sync with null navChatId is a no-op and preserves navigation chatId")
    fun scPerf05_syncNullIsNoOpAndPreservesSavedState() {
        orchestrator.seedCurrentChatId(ChatId("chat-a"))
        savedStateHandle["chatId"] = "existing-from-nav"

        orchestrator.syncActiveChatFromNavigation(null)

        assertEquals(ChatId("chat-a"), orchestrator.currentChatId.value)
        assertEquals("existing-from-nav", savedStateHandle.get<String>("chatId"))
    }

    @Test
    @DisplayName("createNewChat clears orchestrator session and SavedStateHandle chatId")
    fun createNewChatClearsSession() {
        orchestrator.seedCurrentChatId(ChatId("chat-a"))
        savedStateHandle["chatId"] = "chat-a"

        orchestrator.createNewChat()

        assertNull(orchestrator.currentChatId.value)
        assertNull(savedStateHandle.get<String>("chatId"))
    }

    @Test
    fun `chat open reconcile failure logs a warning and shows no user error`() =
        kotlinx.coroutines.test.runTest {
            withRecordingDebugLog { logging ->
                val failingReconciler =
                    object : com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
                        FakeChatPort(),
                        turnSessionRegistry,
                        com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort(),
                        com.browntowndev.enclave.application.usecase.chat.NoopSteerHandoffWriter,
                    ) {
                        override suspend fun invoke(chatId: ChatId?): com.browntowndev.enclave.application.usecase.chat.ReconcileResult =
                            throw IllegalStateException("db down")
                    }
                val failingOrchestrator =
                    InferenceOrchestrator(
                        chatUseCases = FakeChatUseCases(),
                        settingsUseCases = FakeChatSettingsUseCases(),
                        cancelInferenceUseCase = FakeCancelInferenceUseCase(),
                        activeChatTurnSnapshotUseCase = com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(FakeActiveChatTurnSnapshotPort()),
                        requestTurnCancelUseCase = com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(turnSessionRegistry),
                        reconcileDeadTurnsUseCase = failingReconciler,
                        errorHandler = errorHandler,
                        savedStateHandle = SavedStateHandle(),
                        stopPipelineUseCase = com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
                        applicationScope = this,
                    )

                failingOrchestrator.syncActiveChatFromNavigation(ChatId("chat-fail"))
                advanceUntilIdle()

                assertEquals(
                    true,
                    logging.warningWithThrowableCalls.any { it.message.contains("Dead-turn reconciliation failed") },
                )
                assertEquals(emptyList<String>(), errorHandler.handledUserMessages)
            }
        }

    private fun InferenceOrchestrator.seedCurrentChatId(chatId: ChatId?) {
        setPrivateStateFlow("_currentChatId", chatId)
    }



    private fun <T> InferenceOrchestrator.setPrivateStateFlow(
        fieldName: String,
        value: T,
    ) {
        val field = InferenceOrchestrator::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(this) as MutableStateFlow<T>
        flow.value = value
    }
}
