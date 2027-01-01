package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.feature.chat.delegates.SendMessageRequest

import com.browntowndev.enclave.application.usecase.cac.PullCacArtifactsAfterTurnUseCase
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.assistantMessageWithToolCall
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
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
            fakeInferenceOrchestrator(
                chatUseCases = chatUseCases,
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

    @Test
    @DisplayName("ENC-1357 — failed coding turn pulls nothing")
    fun failedCodingTurn_pullsNothing() =
        runTest(testDispatcher) {
            seedTerminalTurn(
                persisted =
                    assistantMessageWithToolCall(
                        id = "msg-1",
                        messageState = MessageState.FAILED,
                        failureKind = "TRANSPORT_FAILURE",
                    ),
                snapshotState = MessageState.FAILED,
                outcome =
                    TurnOutcome.Failed(
                        TurnFailureKind.Classified(ChatInferenceFailureKind.TRANSPORT_FAILURE),
                    ),
            )

            sendAndSettle()

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    @DisplayName("ENC-1357 — blocked coding turn pulls nothing")
    fun blockedCodingTurn_pullsNothing() =
        runTest(testDispatcher) {
            seedTerminalTurn(
                persisted =
                    assistantMessageWithToolCall(
                        id = "msg-1",
                        messageState = MessageState.FAILED,
                        failureKind = "TOOL_BLOCKED",
                    ),
                snapshotState = MessageState.FAILED,
                outcome =
                    TurnOutcome.Failed(TurnFailureKind.Classified(ChatInferenceFailureKind.TOOL_BLOCKED)),
            )

            sendAndSettle()

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    @DisplayName("ENC-1357 — finished-but-not-saved coding turn still pulls via snapshot evidence")
    fun notSavedCodingTurn_pulls() =
        runTest(testDispatcher) {
            seedTerminalTurn(
                persisted =
                    Message(
                        id = MessageId("msg-1"),
                        chatId = ChatId("chat-1"),
                        content = Content(text = ""),
                        role = Role.ASSISTANT,
                        messageState = MessageState.PROCESSING,
                    ),
                snapshotState = MessageState.COMPLETE,
                outcome = TurnOutcome.NotSaved,
                completedButNotSaved = true,
            )

            sendAndSettle()

            val generation = chatUseCases.generateChatResponseUseCase.calls.single()
            assertEquals(
                listOf("chat-1" to generation.assistantMessageId),
                lifecycle.pullAfterTurnCalls,
            )
        }

    private fun seedCompletedTurnWithTool(toolName: String) {
        chatUseCases.generateChatResponseUseCase.flow =
            flow {
                val assistantMessageId = chatUseCases.generateChatResponseUseCase.calls.last().assistantMessageId
                messagePort.seed(
                    listOf(
                        assistantMessageWithToolCall(id = assistantMessageId.value, toolName = toolName),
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
                                        transcriptSegments = codingSegments(toolName),
                                    ),
                            ),
                    ),
                )
            }
    }

    private fun seedTerminalTurn(
        persisted: Message,
        snapshotState: MessageState,
        outcome: TurnOutcome,
        completedButNotSaved: Boolean = false,
    ) {
        chatUseCases.generateChatResponseUseCase.flow =
            flow {
                val assistantMessageId = chatUseCases.generateChatResponseUseCase.calls.last().assistantMessageId
                messagePort.seed(listOf(persisted.copy(id = assistantMessageId)))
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
                                        messageState = snapshotState,
                                        turnPhase = TurnPhase.Terminal(outcome),
                                        completedButNotSaved = completedButNotSaved,
                                        transcriptSegments = codingSegments("run_command"),
                                    ),
                            ),
                    ),
                )
            }
    }

    private fun codingSegments(toolName: String): List<MessageTranscriptSegment> =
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
        )

    private fun kotlinx.coroutines.test.TestScope.sendAndSettle() {
        launch {
            orchestrator.sendMessage(
                scope = this,
                request =
                    SendMessageRequest(
                        input = "Hi",
                        responseMode = ChatResponseMode.Default,
                        selectedImageUris = emptyList(),
                        fileAttachments = emptyList(),
                        initialChatId = null,
                    ),
                onInputCleared = {},
            )
        }
        advanceTimeBy(com.browntowndev.enclave.domain.util.ChatTurnTiming.ASSISTANT_PLACEHOLDER_DELAY_MS)
        advanceUntilIdle()
    }
}
