package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.assistantMessageWithToolCall
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PullCacArtifactsAfterTurnUseCaseTest {
    private val lifecycle = FakeCacSessionLifecyclePort()
    private val messagePort = FakeMessagePort()
    private val useCase = PullCacArtifactsAfterTurnUseCase(lifecycle, messagePort)

    @Test
    fun codingTurn_pullsArtifactsAnchoredToAssistantMessage() =
        runTest {
            seedAssistant(toolName = "run_command")

            useCase(ChatId(CHAT), MessageId("msg-1"))

            assertEquals(listOf(CHAT to MessageId("msg-1")), lifecycle.pullAfterTurnCalls)
        }

    @Test
    fun startSessionOnlyTurn_pullsWithFullCodingSet() =
        runTest {
            seedAssistant(toolName = "start_coding_session")

            useCase(ChatId(CHAT), MessageId("msg-1"))

            assertEquals(listOf(CHAT to MessageId("msg-1")), lifecycle.pullAfterTurnCalls)
        }

    @Test
    fun nonCodingTurn_pullsNothing() =
        runTest {
            seedAssistant(toolName = "web_search")

            useCase(ChatId(CHAT), MessageId("msg-1"))

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun missingMessage_pullsNothing() =
        runTest {
            useCase(ChatId(CHAT), MessageId("msg-missing"))

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun messageFromAnotherChat_pullsNothing() =
        runTest {
            seedAssistant(toolName = "run_command", chatId = "chat-other")

            useCase(ChatId(CHAT), MessageId("msg-1"))

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun failedCodingTurn_pullsNothing() =
        runTest {
            seedAssistant(
                toolName = "run_command",
                messageState = MessageState.FAILED,
                failureKind = "TRANSPORT_FAILURE",
            )

            useCase(ChatId(CHAT), MessageId("msg-1"))

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun blockedCodingTurn_pullsNothing() =
        runTest {
            seedAssistant(
                toolName = "run_command",
                messageState = MessageState.FAILED,
                failureKind = "TOOL_BLOCKED",
            )

            useCase(ChatId(CHAT), MessageId("msg-1"))

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun cancelledCodingTurn_pullsNothing() =
        runTest {
            seedAssistant(toolName = "run_command", messageState = MessageState.CANCELLED)

            useCase(ChatId(CHAT), MessageId("msg-1"))

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun notSavedSnapshotWithCodingTool_pullsDespitePlaceholderRow() =
        runTest {
            // Persistence failed: only the PROCESSING placeholder (no
            // transcript) exists, so the snapshot carries the evidence.
            seedAssistant(toolName = "run_command", messageState = MessageState.PROCESSING)

            useCase(
                ChatId(CHAT),
                MessageId("msg-1"),
                terminalSnapshot("msg-1", completedButNotSaved = true),
            )

            assertEquals(listOf(CHAT to MessageId("msg-1")), lifecycle.pullAfterTurnCalls)
        }

    @Test
    fun notSavedOutcomeSnapshotWithCodingTool_pulls() =
        runTest {
            useCase(
                ChatId(CHAT),
                MessageId("msg-1"),
                terminalSnapshot(
                    "msg-1",
                    outcome = TurnOutcome.NotSaved,
                    completedButNotSaved = true,
                ),
            )

            assertEquals(listOf(CHAT to MessageId("msg-1")), lifecycle.pullAfterTurnCalls)
        }

    @Test
    fun failedSnapshot_pullsNothingEvenWithCodingTool() =
        runTest {
            seedAssistant(toolName = "run_command")

            useCase(
                ChatId(CHAT),
                MessageId("msg-1"),
                terminalSnapshot(
                    "msg-1",
                    outcome = TurnOutcome.Failed(
                        com.browntowndev.enclave.domain.model.chat.TurnFailureKind.Classified(
                            com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind.TRANSPORT_FAILURE,
                        ),
                    ),
                ),
            )

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun blockedSnapshot_pullsNothing() =
        runTest {
            useCase(
                ChatId(CHAT),
                MessageId("msg-1"),
                terminalSnapshot(
                    "msg-1",
                    outcome = TurnOutcome.Failed(
                        com.browntowndev.enclave.domain.model.chat.TurnFailureKind.Classified(
                            com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind.TOOL_BLOCKED,
                        ),
                    ),
                ),
            )

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    @Test
    fun notSavedSnapshotWithoutCodingTool_pullsNothing() =
        runTest {
            useCase(
                ChatId(CHAT),
                MessageId("msg-1"),
                terminalSnapshot("msg-1", toolName = "web_search", completedButNotSaved = true),
            )

            assertTrue(lifecycle.pullAfterTurnCalls.isEmpty())
        }

    private suspend fun seedAssistant(
        toolName: String,
        chatId: String = CHAT,
        messageState: MessageState = MessageState.COMPLETE,
        failureKind: String? = null,
    ) {
        messagePort.saveMessage(
            assistantMessageWithToolCall(
                id = "msg-1",
                chatId = chatId,
                toolName = toolName,
                messageState = messageState,
                failureKind = failureKind,
            ),
        )
    }

    private fun terminalSnapshot(
        messageId: String,
        toolName: String = "run_command",
        outcome: TurnOutcome? = null,
        completedButNotSaved: Boolean = false,
    ): MessageSnapshot =
        MessageSnapshot(
            messageId = MessageId(messageId),
            modelType = ModelType.DEFAULT,
            content = "done",
            thinkingRaw = "",
            isComplete = true,
            completedButNotSaved = completedButNotSaved,
            turnPhase = outcome?.let { TurnPhase.Terminal(it) },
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
        )

    private companion object {
        const val CHAT: String = "chat-1"
    }
}
