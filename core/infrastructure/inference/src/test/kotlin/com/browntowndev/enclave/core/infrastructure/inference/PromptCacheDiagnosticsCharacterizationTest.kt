@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the OpenAI Java SDK surface (third-party SDK boundary).
package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.openai.client.OpenAIClient
import com.openai.models.chat.completions.ChatCompletionCreateParams
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization for the prompt-cache diagnostics lifecycle (ENC-915 slice 1):
 * gating, per-chat state reset on close, and provider extras. Log lines are
 * asserted by message prefix only; wire bytes are pinned by the sibling suites.
 */
class PromptCacheDiagnosticsCharacterizationTest {
    private val loggingPort = FakeLoggingPort()
    private val client = mockk<OpenAIClient>(relaxed = true)

    @Test
    @Tag("characterization")
    fun disabledProvider_emitsNoPromptCacheLogsAcrossTurns() =
        runTest {
            // ZaiInferenceServiceImpl is final; the disabled-provider gating is
            // provider-driven, so an anonymous Base subclass with provider "ZAI"
            // pins the same behavior (cf. TestableBaseOpenAiSdkInferenceService).
            val service =
                object : BaseOpenAiSdkInferenceService(
                    client = client,
                    modelId = "glm-4.6",
                    provider = "ZAI",
                    modelType = ModelType.FAST,
                    baseUrl = null,
                    loggingPort = loggingPort,
                    toolStreamGatePort = FakeToolStreamGatePort(),
                ) {
                    override val tag: String = "ZaiInferenceService"
                    override suspend fun streamChatCompletions(
                        params: ChatCompletionCreateParams,
                        chatId: ChatId?,
                        userMessageId: MessageId?,
                        assistantMessageId: MessageId?,
                        emitEvent: suspend (InferenceEvent) -> Unit,
                    ): StreamedOpenAiResponse = cannedResponse()
                }
            val chatId = ChatId("diagnostics-disabled-test")
            runTurn(service, chatId, firstTurnMessages())
            runTurn(service, chatId, secondTurnMessages())

            val logMessages = loggingPort.debugCalls.map { it.second }
            assertFalse(logMessages.any { it.startsWith("PROMPT_CACHE") })
        }

    @Test
    @Tag("characterization")
    fun closeSession_clearsDiagnosticsStateSoNextTurnHasNoBreakLines() =
        runTest {
            val service = deepSeekService(cannedResponse())
            val chatId = ChatId("diagnostics-clear-test")
            runTurn(service, chatId, firstTurnMessages())
            runTurn(service, chatId, secondTurnMessages())
            assertTrue(
                loggingPort.debugCalls.map { it.second }.any { it.startsWith("PROMPT_CACHE_JSON_BREAK ") },
            )

            service.closeSession()
            val mark = loggingPort.debugCalls.size
            runTurn(service, chatId, secondTurnMessages())

            val newLines = loggingPort.debugCalls.drop(mark).map { it.second }
            assertTrue(newLines.any { it.startsWith("PROMPT_CACHE ") })
            assertFalse(newLines.any { it.contains("JSON_BREAK") })
            assertFalse(newLines.any { it.contains("SIDECAR_DELTA") })
            assertFalse(newLines.any { it.contains("SIDECAR_JSON_DELTA") })
        }

    @Test
    @Tag("characterization")
    fun openRouterTurn_emitsProviderExtrasLine() =
        runTest {
            val service =
                object : OpenRouterInferenceServiceImpl(
                    client = client,
                    modelId = "openai/gpt-5",
                    modelType = ModelType.FAST,
                    openRouterRouting = OpenRouterRoutingConfiguration(),
                    loggingPort = loggingPort,
                    toolStreamGatePort = FakeToolStreamGatePort(),
                ) {
                    override suspend fun streamChatCompletions(
                        params: ChatCompletionCreateParams,
                        chatId: ChatId?,
                        userMessageId: MessageId?,
                        assistantMessageId: MessageId?,
                        emitEvent: suspend (InferenceEvent) -> Unit,
                    ): StreamedOpenAiResponse = cannedResponse()
                }
            runTurn(service, ChatId("diagnostics-openrouter-test"), firstTurnMessages())

            val logMessages = loggingPort.debugCalls.map { it.second }
            assertTrue(logMessages.any { it.startsWith("PROMPT_CACHE ") })
            assertTrue(logMessages.any { it.startsWith("PROMPT_CACHE_OPENROUTER ") })
        }

    @Test
    fun noopPort_turnsSucceedWithNoPromptCacheLogs() =
        runTest {
            val service =
                object : DeepSeekInferenceServiceImpl(
                    client = client,
                    modelId = "deepseek-v4-flash",
                    modelType = ModelType.FAST,
                    baseUrl = "https://api.deepseek.com",
                    loggingPort = loggingPort,
                    toolStreamGatePort = FakeToolStreamGatePort(),
                    promptCacheDiagnostics = NoopPromptCacheDiagnosticsPort,
                ) {
                    override suspend fun streamChatCompletions(
                        params: ChatCompletionCreateParams,
                        chatId: ChatId?,
                        userMessageId: MessageId?,
                        assistantMessageId: MessageId?,
                        emitEvent: suspend (InferenceEvent) -> Unit,
                    ): StreamedOpenAiResponse = cannedResponse()
                }
            val chatId = ChatId("diagnostics-noop-test")
            runTurn(service, chatId, firstTurnMessages())
            runTurn(service, chatId, secondTurnMessages())
            service.closeSession()

            val logMessages = loggingPort.debugCalls.map { it.second }
            assertFalse(logMessages.any { it.startsWith("PROMPT_CACHE") })
        }

    private fun deepSeekService(response: StreamedOpenAiResponse): DeepSeekInferenceServiceImpl =
        object : DeepSeekInferenceServiceImpl(
            client = client,
            modelId = "deepseek-v4-flash",
            modelType = ModelType.FAST,
            baseUrl = "https://api.deepseek.com",
            loggingPort = loggingPort,
            toolStreamGatePort = FakeToolStreamGatePort(),
        ) {
            override suspend fun streamChatCompletions(
                params: ChatCompletionCreateParams,
                chatId: ChatId?,
                userMessageId: MessageId?,
                assistantMessageId: MessageId?,
                emitEvent: suspend (InferenceEvent) -> Unit,
            ): StreamedOpenAiResponse = response
        }

    private suspend fun runTurn(
        service: BaseOpenAiSdkInferenceService,
        chatId: ChatId,
        messages: List<AgentLoopMessage>,
    ) {
        service.completeSingleTurn(
            sessionMessages = messages,
            systemPrompt = "System",
            availableTools = emptyList(),
            allowToolCall = false,
            onTextToken = {},
            onThinkingToken = {},
            options =
                GenerationOptions(
                    reasoningBudget = 0,
                    chatId = chatId,
                ),
        )
    }

    private fun firstTurnMessages(): List<AgentLoopMessage> =
        listOf(
            AgentLoopMessage(id = "u1", role = Role.USER, content = "Hi"),
        )

    private fun secondTurnMessages(): List<AgentLoopMessage> =
        listOf(
            AgentLoopMessage(id = "u1", role = Role.USER, content = "Hi"),
            AgentLoopMessage(id = "a1", role = Role.ASSISTANT, content = "Hello"),
            AgentLoopMessage(id = "u2", role = Role.USER, content = "More"),
        )

    private fun cannedResponse(): StreamedOpenAiResponse =
        StreamedOpenAiResponse(
            emittedAny = true,
            functionCalls = emptyList(),
            responseId = "resp_1",
            providerToolCallIds = emptyList(),
            providerToolItemIds = emptyList(),
            assistantMessageText = "ok",
            inputTokens = 100,
            cacheReadInputTokens = 80,
        )
}
