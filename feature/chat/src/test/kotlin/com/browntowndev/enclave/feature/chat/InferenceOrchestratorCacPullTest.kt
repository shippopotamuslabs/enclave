package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.usecase.cac.PullCacArtifactsAfterTurnUseCase
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceOrchestratorCacPullTest {
    private val turnSessionRegistry = com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry()
    private val testDispatcher = StandardTestDispatcher()

    @RegisterExtension
    @JvmField
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private lateinit var chatUseCases: FakeChatUseCases
    private lateinit var lifecycle: FakeCacSessionLifecyclePort
    private lateinit var messagePort: FakeMessagePort
    private lateinit var orchestrator: InferenceOrchestrator

    @BeforeEach
    fun setUp() {
        val applicationScope = CoroutineScope(SupervisorJob() + testDispatcher)
        chatUseCases = FakeChatUseCases()
        lifecycle = FakeCacSessionLifecyclePort()
        messagePort = FakeMessagePort()
        mockSubmitPrompt(chatUseCases, chatId = ChatId("chat-1"))

        orchestrator =
            InferenceOrchestrator(
                chatUseCases = chatUseCases,
                settingsUseCases = FakeChatSettingsUseCases(),
                cancelInferenceUseCase = FakeCancelInferenceUseCase(),
                activeChatTurnSnapshotUseCase =
                    com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(
                        FakeActiveChatTurnSnapshotPort(),
                    ),
                requestTurnCancelUseCase =
                    com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(turnSessionRegistry),
                reconcileDeadTurnsUseCase =
                    com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
                        FakeChatPort(),
                        turnSessionRegistry,
                        com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort(),
                        com.browntowndev.enclave.application.usecase.chat.NoopSteerHandoffWriter,
                    ),
                errorHandler = FakeViewModelErrorHandler(),
                savedStateHandle = SavedStateHandle(),
                stopPipelineUseCase =
                    com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
                applicationScope = applicationScope,
                pullCacArtifactsAfterTurnUseCase = PullCacArtifactsAfterTurnUseCase(lifecycle, messagePort),
            )
    }

    @Test
    @DisplayName("ENC-1357 — completed coding turn pulls artifacts once, anchored to the assistant message")
    fun codingTurnCompletion_pullsOnce() =
        runTest(testDispatcher) {
            seedCompletedTurnWithTool("run_command")

            sendAndSettle()

            val generation = chatUseCases.generateChatResponseUseCase.calls.single()
            assertEquals(
                listOf("chat-1" to generation.assistantMessageId),
                lifecycle.pullAfterTurnCalls,
            )
            assertTrue(lifecycle.calls.none { it.startsWith("stop:") })
            assertTrue(lifecycle.calls.none { it.startsWith("completeAndStop:") })
        }

    @Test
    @DisplayName("ENC-1357 — completed non-coding turn pulls nothing")
    fun nonCodingTurnCompletion_pullsNothing() =
        runTest(testDispatcher) {
            seedCompletedTurnWithTool("web_search")

            sendAndSettle()

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    @DisplayName("ENC-1357 — incomplete turn pulls nothing")
    fun incompleteTurn_pullsNothing() =
        runTest(testDispatcher) {
            chatUseCases.generateChatResponseUseCase.flow = flowOf()

            sendAndSettle()

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    private fun seedCompletedTurnWithTool(toolName: String) {
        chatUseCases.generateChatResponseUseCase.flow =
            flow {
                val assistantMessageId = chatUseCases.generateChatResponseUseCase.calls.last().assistantMessageId
                messagePort.seed(
                    listOf(
                        Message(
                            id = assistantMessageId,
                            chatId = ChatId("chat-1"),
                            content = Content(text = "done"),
                            role = Role.ASSISTANT,
                            messageState = MessageState.COMPLETE,
                            transcriptSegments =
                                listOf(
                                    MessageTranscriptSegment.ToolCalls(
                                        ordinal = 0,
                                        calls =
                                            listOf(
                                                ToolCallRecord(
                                                    callId = "call-1",
                                                    toolName = toolName,
                                                    status = ToolCallStatus.COMPLETED,
                                                ),
                                            ),
                                    ),
                                ),
                        ),
                    ),
                )
                emit(
                    AccumulatedMessages(
                        messages =
                            mapOf(
                                assistantMessageId to
                                    MessageSnapshot(
                                        messageId = assistantMessageId,
                                        modelType = ModelType.DEFAULT,
                                        content = "done",
                                        thinkingRaw = "",
                                        isComplete = true,
                                    ),
                            ),
                    ),
                )
            }
    }

    private fun kotlinx.coroutines.test.TestScope.sendAndSettle() {
        launch {
            orchestrator.sendMessage(
                scope = this,
                input = "Hi",
                responseMode = ChatResponseMode.Default,
                selectedImageUris = emptyList(),
                fileAttachments = emptyList(),
                initialChatId = null,
                onInputCleared = {},
            )
        }
        advanceTimeBy(com.browntowndev.enclave.domain.util.ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
        advanceUntilIdle()
    }
}
