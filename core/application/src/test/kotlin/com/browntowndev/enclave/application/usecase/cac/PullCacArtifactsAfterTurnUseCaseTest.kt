package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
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

    private suspend fun seedAssistant(
        toolName: String,
        chatId: String = CHAT,
    ) {
        messagePort.saveMessage(
            Message(
                id = MessageId("msg-1"),
                chatId = ChatId(chatId),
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
        )
    }

    private companion object {
        const val CHAT: String = "chat-1"
    }
}
