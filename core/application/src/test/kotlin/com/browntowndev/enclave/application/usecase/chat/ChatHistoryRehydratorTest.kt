package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.core.testing.FakeCommittedInferencePromptPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.ChatSummary
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatHistoryRehydratorTest {
    @Test
    fun `rehydrator uses committed inference prompt for prior user message`() =
        runTest {
            val priorUser =
                Message(
                    id = MessageId("prior-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "search query"),
                    role = Role.USER,
                )
            val priorAssistant =
                Message(
                    id = MessageId("prior-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = "Previous answer"),
                    role = Role.ASSISTANT,
                )
            val currentUser =
                Message(
                    id = MessageId("current-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "follow up"),
                    role = Role.USER,
                )
            val activeAssistant =
                Message(
                    id = MessageId("active-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = ""),
                    role = Role.ASSISTANT,
                )
            val committedPrompt =
                "# RELEVANT WEB SEARCH RESULTS:\nresult-text-abc\n\n" +
                    "search query\n\n[Metadata: Sent at Tuesday, May 26, 2026 at 3:44 PM]"
            val committedPrompts = FakeCommittedInferencePromptPort()
            committedPrompts.commit(
                userMessageId = priorUser.id,
                content = committedPrompt,
            )
            val repository =
                FakeMessagePort(
                    initial = listOf(priorUser, priorAssistant, currentUser, activeAssistant),
                )
            val service = FakeInferenceService()
            val rehydrator =
                ChatHistoryRehydrator(
                    messageRepository = repository,
                    committedInferencePrompts = committedPrompts,
                )

            rehydrator(
                chatId = ChatId("chat"),
                userMessageId = currentUser.id,
                assistantMessageId = activeAssistant.id,
                service = service,
            )

            val history = service.getHistory()
            assertEquals(committedPrompt, history.first().content)
            assertFalse(history.first().content == priorUser.content.text)
        }

    @Test
    fun `rehydrator excludes active messages and formats saved vision analyses`() =
        runTest {
            val priorUser =
                Message(
                    id = MessageId("prior-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "", imageUris = listOf("file:///prior.jpg")),
                    role = Role.USER,
                )
            val priorAssistant =
                Message(
                    id = MessageId("prior-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = "Previous answer"),
                    role = Role.ASSISTANT,
                )
            val currentUser =
                Message(
                    id = MessageId("current-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "Newest question"),
                    role = Role.USER,
                )
            val activeAssistant =
                Message(
                    id = MessageId("active-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = ""),
                    role = Role.ASSISTANT,
                )
            val repository =
                FakeMessagePort(
                    initial = listOf(priorUser, priorAssistant, currentUser, activeAssistant),
                )
            repository.saveVisionAnalysis(
                userMessageId = priorUser.id,
                imageUri = "file:///prior.jpg",
                promptText = "",
                analysisText = "A cracked pipe joint under the sink.",
                modelType = ModelType.VISION,
            )
            val service = FakeInferenceService()
            val rehydrator =
                ChatHistoryRehydrator(
                    messageRepository = repository,
                )

            rehydrator(
                chatId = ChatId("chat"),
                userMessageId = currentUser.id,
                assistantMessageId = activeAssistant.id,
                service = service,
            )

            val history = service.getHistory()
            assertEquals(2, history.size)
            assertTrue(history.first().content.contains("A cracked pipe joint under the sink."))
            assertFalse(history.first().content.contains("[User attached one or more images]"))
            assertEquals("Previous answer", history[1].content)
        }

    @Test
    fun `rehydrator falls back to image placeholder when no vision analysis exists`() =
        runTest {
            val priorUser =
                Message(
                    id = MessageId("prior-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "", imageUris = listOf("file:///prior.jpg")),
                    role = Role.USER,
                )
            val repository = FakeMessagePort(initial = listOf(priorUser))
            val service = FakeInferenceService()
            val rehydrator =
                ChatHistoryRehydrator(
                    messageRepository = repository,
                )

            rehydrator(
                chatId = ChatId("chat"),
                userMessageId = MessageId("current-user"),
                assistantMessageId = MessageId("active-assistant"),
                service = service,
            )

            assertEquals("[User attached one or more images]", service.getHistory().single().content)
        }

    @Test
    fun `rehydrator replaces stale service history`() =
        runTest {
            val priorUser =
                Message(
                    id = MessageId("prior-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "word ".repeat(200)),
                    role = Role.USER,
                )
            val repository = FakeMessagePort(initial = listOf(priorUser))
            val service = FakeInferenceService()
            service.setHistory(listOf(ChatMessage(Role.USER, "stale history")))
            val rehydrator =
                ChatHistoryRehydrator(
                    messageRepository = repository,
                )

            rehydrator(
                chatId = ChatId("chat"),
                userMessageId = MessageId("current-user"),
                assistantMessageId = MessageId("active-assistant"),
                service = service,
            )

            assertFalse(service.getHistory().any { it.content == "stale history" })
        }

    @Test
    fun `rehydrator prepends saved summary as system context`() =
        runTest {
            val summary =
                ChatSummary(
                    chatId = ChatId("chat"),
                    content = "The user prefers concise answers.",
                    lastSummarizedMessageId = null,
                )
            val repository = FakeMessagePort()
            repository.saveChatSummary(summary)
            val service = FakeInferenceService()
            val rehydrator =
                ChatHistoryRehydrator(
                    messageRepository = repository,
                )

            rehydrator(
                chatId = ChatId("chat"),
                userMessageId = MessageId("current-user"),
                assistantMessageId = MessageId("active-assistant"),
                service = service,
            )

            assertEquals(Role.SYSTEM, service.getHistory().single().role)
            assertTrue(
                service
                    .getHistory()
                    .single()
                    .content
                    .contains(summary.content),
            )
        }

    @Test
    fun `prior assistant UserSteer segment expands to one envelope user message in segment order`() =
        runTest {
            val priorUser =
                Message(
                    id = MessageId("prior-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "write the plan"),
                    role = Role.USER,
                )
            val priorAssistant =
                Message(
                    id = MessageId("prior-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = "HiGo"),
                    role = Role.ASSISTANT,
                    transcriptSegments =
                        listOf(
                            MessageTranscriptSegment.Thinking(ordinal = 0, text = "pondering"),
                            MessageTranscriptSegment.AssistantText(ordinal = 1, text = "Hi"),
                            MessageTranscriptSegment.UserSteer(ordinal = 2, verbatim = "use rust"),
                            MessageTranscriptSegment.AssistantText(ordinal = 3, text = "Go"),
                        ),
                )
            val currentUser =
                Message(
                    id = MessageId("current-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "follow up"),
                    role = Role.USER,
                )
            val activeAssistant =
                Message(
                    id = MessageId("active-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = ""),
                    role = Role.ASSISTANT,
                )
            val repository =
                FakeMessagePort(
                    initial = listOf(priorUser, priorAssistant, currentUser, activeAssistant),
                )
            val service = FakeInferenceService()

            ChatHistoryRehydrator(messageRepository = repository)(
                chatId = ChatId("chat"),
                userMessageId = currentUser.id,
                assistantMessageId = activeAssistant.id,
                service = service,
            )

            val history = service.getHistory()
            assertEquals(
                listOf("write the plan", "Hi", SteeringEnvelope.modelFacing("use rust"), "Go"),
                history.map { it.content },
            )
            assertEquals(
                listOf(Role.USER, Role.ASSISTANT, Role.USER, Role.ASSISTANT),
                history.map { it.role },
            )
            assertEquals(
                1,
                history.count { it.content == SteeringEnvelope.modelFacing("use rust") },
            )
        }

    @Test
    fun `blank-content assistant turn with a UserSteer segment still emits the envelope once`() =
        runTest {
            val priorUser =
                Message(
                    id = MessageId("prior-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "write the plan"),
                    role = Role.USER,
                )
            val priorAssistant =
                Message(
                    id = MessageId("prior-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = ""),
                    role = Role.ASSISTANT,
                    transcriptSegments =
                        listOf(
                            MessageTranscriptSegment.Thinking(ordinal = 0, text = "pondering"),
                            MessageTranscriptSegment.UserSteer(ordinal = 1, verbatim = "use rust"),
                        ),
                )
            val currentUser =
                Message(
                    id = MessageId("current-user"),
                    chatId = ChatId("chat"),
                    content = Content(text = "follow up"),
                    role = Role.USER,
                )
            val activeAssistant =
                Message(
                    id = MessageId("active-assistant"),
                    chatId = ChatId("chat"),
                    content = Content(text = ""),
                    role = Role.ASSISTANT,
                )
            val repository =
                FakeMessagePort(
                    initial = listOf(priorUser, priorAssistant, currentUser, activeAssistant),
                )
            val service = FakeInferenceService()

            ChatHistoryRehydrator(messageRepository = repository)(
                chatId = ChatId("chat"),
                userMessageId = currentUser.id,
                assistantMessageId = activeAssistant.id,
                service = service,
            )

            val history = service.getHistory()
            assertEquals(
                listOf("write the plan", SteeringEnvelope.modelFacing("use rust")),
                history.map { it.content },
            )
            assertEquals(
                1,
                history.count { it.content == SteeringEnvelope.modelFacing("use rust") },
            )
        }
}
