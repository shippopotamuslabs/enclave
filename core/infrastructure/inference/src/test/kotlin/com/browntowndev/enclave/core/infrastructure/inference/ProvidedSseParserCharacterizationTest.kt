package com.browntowndev.enclave.core.infrastructure.inference

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class ProvidedSseParserCharacterizationTest {
    private val parser = ProvidedSseParser()

    @Test
    @Tag("characterization")
    fun `index-less continuation appends arguments to the most recent call`() =
        runTest {
            val state = ProvidedSseParser.SseState()
            parser.processSseLine(
                line =
                    """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"web_search","arguments":"AA"}}]},"finish_reason":"tool_calls"}]}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )
            parser.processSseLine(
                line = """data: {"choices":[{"delta":{"tool_calls":[{"function":{"arguments":"BB"}}]}}]}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )

            val result = with(parser) { state.toResult() }

            assertEquals(1, result.toolCalls.size)
            assertEquals("web_search", result.toolCalls[0].name)
            assertEquals("AABB", result.toolCalls[0].argumentsJson)
        }

    @Test
    @Tag("characterization")
    fun `index-less delta carrying a new id and name reserves a fresh call`() =
        runTest {
            val state = ProvidedSseParser.SseState()
            parser.processSseLine(
                line =
                    """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"foo","arguments":"AA"}}]},"finish_reason":"tool_calls"}]}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )
            parser.processSseLine(
                line = """data: {"choices":[{"delta":{"tool_calls":[{"id":"c2","function":{"name":"bar","arguments":"BB"}}]}}]}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )

            val result = with(parser) { state.toResult() }

            assertEquals(listOf("foo", "bar"), result.toolCalls.map { it.name })
            assertEquals(listOf("AA", "BB"), result.toolCalls.map { it.argumentsJson })
        }

    @Test
    fun `captures resolved model slug after fallback substitution`() =
        runTest {
            val state = ProvidedSseParser.SseState()
            parser.processSseLine(
                line = """data: {"model":"nvidia/nemotron-3.5-lightning:free","choices":[{"delta":{"content":"Hi"},"finish_reason":"stop"}]}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )

            val result = with(parser) { state.toResult() }

            assertEquals("nvidia/nemotron-3.5-lightning:free", result.resolvedModelId)
        }

    @Test
    fun `captures token usage cache hits and provider reported cost from terminal chunk`() =
        runTest {
            val state = ProvidedSseParser.SseState()
            parser.processSseLine(
                line = """data: {"choices":[{"delta":{"content":"Hi"},"finish_reason":"stop"}]}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )
            parser.processSseLine(
                line =
                    """data: {"choices":[],"usage":{"prompt_tokens":100,"completion_tokens":25,"cost":0.0042,"prompt_tokens_details":{"cached_tokens":40}}}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )

            val usage = with(parser) { state.toResult() }.usage

            assertEquals(100, usage?.inputTokens)
            assertEquals(25, usage?.outputTokens)
            assertEquals(40, usage?.cacheReadInputTokens)
            assertEquals(java.math.BigDecimal("0.0042"), usage?.reportedCostUsd)
        }

    @Test
    fun `ignores negative token counts and negative cost in usage chunk`() =
        runTest {
            val state = ProvidedSseParser.SseState()
            parser.processSseLine(
                line = """data: {"choices":[{"delta":{"content":"Hi"},"finish_reason":"stop"}],"usage":{"prompt_tokens":-1,"completion_tokens":-5,"cost":-0.1}}""",
                state = state,
                onTextToken = {},
                onThinkingToken = {},
            )

            assertEquals(null, with(parser) { state.toResult() }.usage)
        }
}
