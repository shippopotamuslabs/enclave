package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.usecase.chat.TRANSCRIPT_SEGMENT_SEPARATOR
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class PersistAccumulatedChatMessagesUseCaseTest {
    private fun manager(chatRepository: FakeChatPort): ChatGenerationAccumulatorManager =
        ChatGenerationAccumulatorManager(
            mode = Mode.DEFAULT,
            chatId = ChatId("chat"),
            userMessageId = MessageId("user"),
            defaultAssistantMessageId = MessageId("assistant"),
            chatRepository = chatRepository,
            clock = SystemClock(),)

    private fun persistUseCase(
        chatRepository: FakeChatPort,
        extractedUrls: Set<String> = emptySet(),
        embeddingEngine: FakeEmbeddingEngine = FakeEmbeddingEngine(),
    ): PersistAccumulatedChatMessagesUseCase =
        PersistAccumulatedChatMessagesUseCase(
            chatRepository = chatRepository,
            messageRepository = FakeMessagePort(),
            embeddingEngine = embeddingEngine,
            extractedUrls = extractedUrls,
        )

    @Test
    fun `persist keeps content verbatim with no persist-time tool janitor`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)
            val persistUseCase = persistUseCase(chatRepository)

            manager.reduce(
                MessageGenerationState.GeneratingText(
                    "Hello ",
                    ModelType.DEFAULT,
                ),
            )
            manager.reduce(
                MessageGenerationState.GeneratingText(
                    "world",
                    ModelType.DEFAULT,
                ),
            )
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))
            persistUseCase(manager)

            val persisted = chatRepository.persistAllMessageDataCalls.single()
            assertEquals("Hello world", persisted.content)
            assertEquals(MessageState.COMPLETE, persisted.messageState)
            assertEquals(null, persisted.failureKind)
        }

    @Test
    fun `FAAL-PS-01 mined tool call produces a segment and no text`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)
            val persistUseCase = persistUseCase(chatRepository)

            manager.reduce(
                MessageGenerationState.ToolCallsStarted(
                    listOf(
                        com.browntowndev.enclave.domain.model.inference.AgentToolCall(
                            callId = "c1",
                            name = "web_search",
                            argumentsJson = """{"query":"cats"}""",
                        ),
                    ),
                    ModelType.DEFAULT,
                ),
            )
            manager.reduce(
                MessageGenerationState.ToolCallFinished(
                    callId = "c1",
                    toolName = "web_search",
                    resultJson = "{}",
                    softFailure = false,
                    truncated = false,
                    modelType = ModelType.DEFAULT,
                ),
            )
            manager.reduce(
                MessageGenerationState.GeneratingText("Final answer", ModelType.DEFAULT),
            )
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))
            persistUseCase(manager)

            val persisted = chatRepository.persistAllMessageDataCalls.single()
            assertEquals("Final answer", persisted.content)
            assertFalse(persisted.content.contains("tool_call"), "FAAL-PS-01 no tool markup in text")
            val segments = chatRepository.persistAllMessageDataSegments.single()
            val wave = segments.filterIsInstance<MessageTranscriptSegment.ToolCalls>().single()
            assertEquals(1, wave.calls.size)
            assertEquals("web_search", wave.calls.single().toolName)
        }

    @Test
    fun `FAAL-PS-02 content length guard caps before Room write`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)
            val persistUseCase = persistUseCase(chatRepository)
            val maxPersistContentChars = 100_000

            manager.reduce(
                MessageGenerationState.GeneratingText(
                    "x".repeat(maxPersistContentChars + 1),
                    ModelType.DEFAULT,
                ),
            )
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))
            persistUseCase(manager)

            val persisted = chatRepository.persistAllMessageDataCalls.single()
            assertTrue(
                persisted.content.length <= maxPersistContentChars,
                "FAAL-PS-02 persisted content length",
            )
        }

    @Test
    fun `FAAL-PS-03 persist applies no tool-trace janitor to content`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)
            val persistUseCase = persistUseCase(chatRepository)

            manager.reduce(
                MessageGenerationState.GeneratingText("Plain answer", ModelType.DEFAULT),
            )
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))
            persistUseCase(manager)

            val persisted = chatRepository.persistAllMessageDataCalls.single()
            assertEquals("Plain answer", persisted.content)
        }

    @Test
    fun `persist use case keeps incomplete messages in processing state`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)

            manager.reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
            val persistUseCase = persistUseCase(chatRepository)
            persistUseCase(manager)

            assertEquals(1, chatRepository.persistAllMessageDataCalls.size)
            assertEquals(MessageState.PROCESSING, chatRepository.persistAllMessageDataCalls.single().messageState)
        }

    @Test
    fun `persist use case applies extracted flag to sources before persisting`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)

            val source1 =
                WebSearchSource(
                    messageId = MessageId("assistant"),
                    title = "Result 1",
                    url = "https://example.com/page1",
                    content = "Content 1",
                    score = 0.9,
                    extracted = false,
                )
            val source2 =
                WebSearchSource(
                    messageId = MessageId("assistant"),
                    title = "Result 2",
                    url = "https://example.com/page2",
                    content = "Content 2",
                    score = 0.8,
                    extracted = false,
                )

            manager.reduce(MessageGenerationState.WebSearchSourcesAttached(listOf(source1, source2), ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))

            val extractedUrls = setOf("https://example.com/page1")
            val persistUseCase = persistUseCase(chatRepository, extractedUrls = extractedUrls)
            persistUseCase(manager)

            // The persisted sources should have extracted=true for URLs in extractedUrls
            val persistedSources = chatRepository.persistAllMessageDataSources.single()
            assertEquals(2, persistedSources.size)
            assertTrue(
                persistedSources.first { it.url == "https://example.com/page1" }.extracted,
                "Source whose URL is in extractedUrls should have extracted=true",
            )
            assertFalse(
                persistedSources.first { it.url == "https://example.com/page2" }.extracted,
                "Source whose URL is NOT in extractedUrls should have extracted=false",
            )

            // markWebSearchSourcesExtracted should also be called as a safety net
            assertEquals(listOf(extractedUrls.toList()), chatRepository.markWebSearchSourcesExtractedCalls)
        }

    @Test
    fun `persist passes transcript segments stitched consistently with thinking_raw and content`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)
            manager.reduce(MessageGenerationState.Processing(ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("wave-a-", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("reply1", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.ThinkingLive("wave-b-", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.GeneratingText("reply2", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))

            val persistUseCase = persistUseCase(chatRepository)
            persistUseCase(manager)

            val assistantAcc = manager.messages.getValue(MessageId("assistant"))
            val segments = chatRepository.persistAllMessageDataSegments.single()
            assertEquals(4, segments.size)

            val stitchedThinking =
                segments
                    .filterIsInstance<MessageTranscriptSegment.Thinking>()
                    .joinToString(TRANSCRIPT_SEGMENT_SEPARATOR) { it.text }
            val stitchedAnswer =
                segments
                    .filterIsInstance<MessageTranscriptSegment.AssistantText>()
                    .joinToString("") { it.text }

            assertEquals(assistantAcc.thinkingRaw.toString(), stitchedThinking)
            assertEquals(assistantAcc.content.toString(), stitchedAnswer)
        }

    @Test
    fun `embedding Exception is degraded and message stays saved`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)
            val embeddingEngine = FakeEmbeddingEngine().apply { failure = IllegalStateException("embedding unavailable") }
            val persistUseCase = persistUseCase(chatRepository, embeddingEngine = embeddingEngine)

            manager.reduce(MessageGenerationState.GeneratingText("reply", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))
            persistUseCase(manager)

            assertEquals(1, chatRepository.persistAllMessageDataCalls.size)
            assertEquals("reply", chatRepository.persistAllMessageDataCalls.single().content)
        }

    @Test
    fun `embedding Error propagates unchanged instead of degrading`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager = manager(chatRepository)
            val error = AssertionError("embedding boom")
            val embeddingEngine = FakeEmbeddingEngine().apply { failure = error }
            val persistUseCase = persistUseCase(chatRepository, embeddingEngine = embeddingEngine)

            manager.reduce(MessageGenerationState.GeneratingText("reply", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))

            val thrown = assertThrows<AssertionError> { persistUseCase(manager) }
            assertSame(error, thrown)
            // The message write itself already happened before embedding.
            assertEquals(1, chatRepository.persistAllMessageDataCalls.size)
        }

    @Test
    fun `embedding Error still persists remaining messages and extracted flags before propagating`() =
        runTest {
            val chatRepository = FakeChatPort()
            val manager =
                ChatGenerationAccumulatorManager(
                    mode = Mode.COUNCIL,
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("user"),
                    defaultAssistantMessageId = MessageId("assistant"),
                    chatRepository = chatRepository,
                    clock = SystemClock(),
                )
            val error = AssertionError("embedding boom")
            val embeddingEngine = FakeEmbeddingEngine().apply { failure = error }
            val persistUseCase =
                persistUseCase(
                    chatRepository,
                    extractedUrls = setOf("https://example.com/page1"),
                    embeddingEngine = embeddingEngine,
                )

            manager.reduce(MessageGenerationState.GeneratingText("first reply", ModelType.DRAFT_ONE))
            manager.reduce(MessageGenerationState.GeneratingText("second reply", ModelType.MAIN))
            manager.reduce(MessageGenerationState.Finished(ModelType.DRAFT_ONE))
            manager.reduce(MessageGenerationState.Finished(ModelType.MAIN))

            val thrown = assertThrows<AssertionError> { persistUseCase(manager) }
            assertSame(error, thrown)
            // Both messages were persisted despite the first embedding Error.
            assertEquals(2, chatRepository.persistAllMessageDataCalls.size)
            // The extracted-flag step after the loop still ran.
            assertEquals(
                listOf(listOf("https://example.com/page1")),
                chatRepository.markWebSearchSourcesExtractedCalls,
            )
        }

    @Test
    fun `extracted-flag Exception is degraded and messages stay saved`() =
        runTest {
            val chatRepository = FakeChatPort().apply {
                markWebSearchSourcesExtractedFailure = IllegalStateException("flag write failed")
            }
            val manager = manager(chatRepository)
            val persistUseCase =
                persistUseCase(chatRepository, extractedUrls = setOf("https://example.com/page1"))

            manager.reduce(MessageGenerationState.GeneratingText("reply", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))
            persistUseCase(manager)

            assertEquals(1, chatRepository.persistAllMessageDataCalls.size)
        }

    @Test
    fun `extracted-flag Error propagates unchanged instead of degrading`() =
        runTest {
            val error = AssertionError("flag boom")
            val chatRepository = FakeChatPort().apply { markWebSearchSourcesExtractedFailure = error }
            val manager = manager(chatRepository)
            val persistUseCase =
                persistUseCase(chatRepository, extractedUrls = setOf("https://example.com/page1"))

            manager.reduce(MessageGenerationState.GeneratingText("reply", ModelType.DEFAULT))
            manager.reduce(MessageGenerationState.Finished(ModelType.DEFAULT))

            val thrown = assertThrows<AssertionError> { persistUseCase(manager) }
            assertSame(error, thrown)
        }

    @Test
    fun `failed and blocked turns persist zero error copy and partial streams keep only streamed text`() =
        runTest {
            val failedRepo = FakeChatPort()
            val failedManager = manager(failedRepo)
            failedManager.reduce(
                MessageGenerationState.Failed(
                    error = ProvidedInferenceException.Upstream(502, "upstream_error"),
                    modelType = ModelType.DEFAULT,
                ),
            )
            persistUseCase(failedRepo)(failedManager)
            assertEquals("", failedRepo.persistAllMessageDataCalls.single().content)
            // Slice G chomp: the accumulator path persists the durable
            // outcome, never COMPLETE + null kind for a failed turn.
            val failedPersisted = failedRepo.persistAllMessageDataCalls.single()
            assertEquals(MessageState.FAILED, failedPersisted.messageState)
            assertEquals("PROVIDED_UPSTREAM_ERROR", failedPersisted.failureKind)

            val unknownRepo = FakeChatPort()
            val unknownManager = manager(unknownRepo)
            unknownManager.reduce(
                MessageGenerationState.Failed(
                    error = IllegalStateException("internal stack secret"),
                    modelType = ModelType.DEFAULT,
                ),
            )
            persistUseCase(unknownRepo)(unknownManager)
            assertEquals("", unknownRepo.persistAllMessageDataCalls.single().content)

            val blockedRepo = FakeChatPort()
            val blockedManager = manager(blockedRepo)
            blockedManager.reduce(
                MessageGenerationState.Blocked(
                    reason = "Safety policy triggered",
                    modelType = ModelType.DEFAULT,
                ),
            )
            persistUseCase(blockedRepo)(blockedManager)
            val blockedPersisted = blockedRepo.persistAllMessageDataCalls.single()
            assertEquals(MessageState.FAILED, blockedPersisted.messageState)
            assertEquals("TOOL_BLOCKED", blockedPersisted.failureKind)
            val blockedContent = blockedPersisted.content
            assertEquals("", blockedContent)
            assertFalse(blockedContent.contains("[Blocked:"))

            val partialRepo = FakeChatPort()
            val partialManager = manager(partialRepo)
            partialManager.reduce(MessageGenerationState.GeneratingText("Partial answer", ModelType.DEFAULT))
            partialManager.reduce(
                MessageGenerationState.Failed(
                    error = ProvidedInferenceException.StreamEndedUnexpectedly(),
                    modelType = ModelType.DEFAULT,
                ),
            )
            persistUseCase(partialRepo)(partialManager)
            assertEquals("Partial answer", partialRepo.persistAllMessageDataCalls.single().content)
        }
}
