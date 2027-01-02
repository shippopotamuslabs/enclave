package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class GatewaySseParserTest {
    private val parser = GatewaySseParser()

    private suspend fun GatewaySseParser.SseState.feed(
        vararg lines: String,
        onText: suspend (String) -> Unit = {},
        onThinking: suspend (String) -> Unit = {},
    ) {
        lines.forEach { parser.processSseLine(it, this, onText, onThinking) }
    }

    private fun data(json: String) = "data: $json"

    @Test
    fun `text and thinking deltas stream through callbacks and assemble`() =
        runTest {
            val state = GatewaySseParser.SseState()
            val texts = mutableListOf<String>()
            val thinks = mutableListOf<String>()
            state.feed(
                "event: thinking_delta",
                data("""{"type":"thinking_delta","text":"hmm "}"""),
                data("""{"type":"text_delta","text":"Hel"}"""),
                data("""{"type":"thinking_delta","text":"ok"}"""),
                data("""{"type":"text_delta","text":"lo"}"""),
                data("""{"type":"done","finishReason":"stop"}"""),
                onText = { texts += it },
                onThinking = { thinks += it },
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }

            assertEquals(listOf("Hel", "lo"), texts)
            assertEquals(listOf("hmm ", "ok"), thinks)
            assertEquals("Hello", result.assistantText)
            assertEquals("hmm ok", result.providerReasoningContent)
            assertEquals(AgentFinishReason.Stop, result.finishReason)
        }

    @Test
    fun `final tool_call events win over deltas without duplicating calls`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data("""{"type":"tool_call_delta","index":0,"id":"c1","name":"web_search","argumentsDelta":"{\"q\":"}"""),
                data("""{"type":"tool_call_delta","index":0,"argumentsDelta":"\"cats\"}"}"""),
                data("""{"type":"tool_call","id":"c1","name":"web_search","arguments":"{\"q\":\"cats\"}"}"""),
                data("""{"type":"done","finishReason":"tool_use"}"""),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }

            assertEquals(1, result.toolCalls.size)
            assertEquals("c1", result.toolCalls[0].id)
            assertEquals("web_search", result.toolCalls[0].name)
            assertEquals("""{"q":"cats"}""", result.toolCalls[0].argumentsJson)
            assertEquals(AgentFinishReason.ToolUse, result.finishReason)
        }

    @Test
    fun `delta assembly is the fallback when no final tool_call arrives`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data("""{"type":"tool_call_delta","index":1,"id":"c2","name":"bar","argumentsDelta":"BB","thoughtSignature":"sig-2"}"""),
                data("""{"type":"tool_call_delta","index":0,"id":"c1","name":"foo","argumentsDelta":"AA"}"""),
                data("""{"type":"done","finishReason":"tool_use"}"""),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }

            assertEquals(listOf("foo", "bar"), result.toolCalls.map { it.name })
            assertEquals(listOf("AA", "BB"), result.toolCalls.map { it.argumentsJson })
            assertEquals("sig-2", result.toolCalls[1].thoughtSignature)
        }

    @Test
    fun `mixed stream merges finals over matching deltas and retains delta-only calls`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data("""{"type":"tool_call_delta","index":0,"id":"c1","name":"web_search","argumentsDelta":"{\"q\":"}"""),
                data("""{"type":"tool_call_delta","index":1,"id":"c2","name":"web_extract","argumentsDelta":"{\"url\":","thoughtSignature":"delta-sig"}"""),
                data("""{"type":"tool_call","id":"c1","name":"web_search","arguments":"{\"q\":\"cats\"}"}"""),
                data("""{"type":"done","finishReason":"tool_use"}"""),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }

            assertEquals(2, result.toolCalls.size)
            assertEquals("c1", result.toolCalls[0].id)
            assertEquals("""{"q":"cats"}""", result.toolCalls[0].argumentsJson)
            assertEquals("c2", result.toolCalls[1].id)
            assertEquals("web_extract", result.toolCalls[1].name)
            assertEquals("""{"url":""", result.toolCalls[1].argumentsJson)
            assertEquals("delta-sig", result.toolCalls[1].thoughtSignature)
        }

    @Test
    fun `final without signature keeps the delta thought signature`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data("""{"type":"tool_call_delta","index":0,"id":"c1","name":"run_command","argumentsDelta":"{}","thoughtSignature":"delta-sig"}"""),
                data("""{"type":"tool_call","id":"c1","name":"run_command","arguments":"{}"}"""),
                data("""{"type":"done","finishReason":"tool_use"}"""),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }

            assertEquals(1, result.toolCalls.size)
            assertEquals("delta-sig", result.toolCalls[0].thoughtSignature)
        }

    @Test
    fun `gemini-style final-only tool calls carry the thought signature`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data(
                    """{"type":"tool_call","id":"call_0","name":"run_command","arguments":"{\"command\":\"ls\"}","thoughtSignature":"sig-xyz"}""",
                ),
                data("""{"type":"done","finishReason":"tool_use"}"""),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = false) }

            assertEquals(1, result.toolCalls.size)
            assertEquals("sig-xyz", result.toolCalls[0].thoughtSignature)
            assertEquals(AgentFinishReason.ToolUse, result.finishReason)
        }

    @Test
    fun `usage captures input output cached reasoning and cost`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data("""{"type":"text_delta","text":"hi"}"""),
                data(
                    """{"type":"usage","usage":{"inputTokens":100,"outputTokens":25,"cachedTokens":40,"reasoningTokens":9,"costUsd":0.0042}}""",
                ),
                data("""{"type":"done","finishReason":"stop","resolvedModelId":"openai/gpt-5"}"""),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }
            val usage = result.usage

            assertEquals(100, usage?.inputTokens)
            assertEquals(25, usage?.outputTokens)
            assertEquals(40, usage?.cacheReadInputTokens)
            assertEquals(9, usage?.reasoningTokens)
            assertEquals(BigDecimal("0.0042"), usage?.reportedCostUsd)
            assertEquals("openai/gpt-5", result.resolvedModelId)
        }

    @Test
    fun `negative usage values are ignored and yield no usage`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data("""{"type":"text_delta","text":"hi"}"""),
                data("""{"type":"usage","usage":{"inputTokens":-1,"outputTokens":-5,"costUsd":-0.1}}"""),
                data("""{"type":"done","finishReason":"stop"}"""),
            )

            assertNull(with(parser) { state.toResult(includeProvidedOnlyCodes = true) }.usage)
        }

    @Test
    fun `finish reasons map stop max_tokens other and tool calls win`() =
        runTest {
            suspend fun finishOf(vararg lines: String): AgentFinishReason {
                val state = GatewaySseParser.SseState()
                state.feed(*lines)
                return with(parser) { state.toResult(includeProvidedOnlyCodes = true) }.finishReason
            }

            assertEquals(
                AgentFinishReason.Stop,
                finishOf(data("""{"type":"done","finishReason":"stop"}""")),
            )
            assertEquals(
                AgentFinishReason.MaxTokens,
                finishOf(data("""{"type":"done","finishReason":"max_tokens"}""")),
            )
            assertEquals(
                AgentFinishReason.Other("other"),
                finishOf(data("""{"type":"done","finishReason":"other"}""")),
            )
            assertEquals(
                AgentFinishReason.ToolUse,
                finishOf(
                    data("""{"type":"tool_call","id":"c1","name":"web_search","arguments":"{}"}"""),
                    data("""{"type":"done","finishReason":"stop"}"""),
                ),
            )
        }

    @Test
    fun `error event maps by code with the Provided-only billing distinction`() =
        runTest {
            suspend fun errorOf(
                includeProvidedOnlyCodes: Boolean,
                code: String,
            ): Throwable {
                val state = GatewaySseParser.SseState()
                state.feed(data("""{"type":"error","code":"$code","message":"boom"}"""))
                return runCatching {
                    with(parser) { state.toResult(includeProvidedOnlyCodes = includeProvidedOnlyCodes) }
                }.exceptionOrNull() ?: error("expected failure for $code")
            }

            assertTrue(errorOf(true, "allowance_exceeded") is ProvidedInferenceException.AllowanceExhausted)
            assertTrue(errorOf(true, "provided_key_not_provisioned") is ProvidedInferenceException.KeyNotProvisioned)
            assertTrue(errorOf(true, "unauthenticated") is ProvidedInferenceException.Unauthenticated)

            val byokAllowance = errorOf(false, "allowance_exceeded")
            assertTrue(byokAllowance is ProvidedInferenceException.Upstream, "$byokAllowance")
            assertEquals("allowance_exceeded", (byokAllowance as ProvidedInferenceException.Upstream).code)

            val byokRejected = errorOf(false, "byok_key_rejected")
            assertTrue(byokRejected is ProvidedInferenceException.Upstream, "$byokRejected")
            assertEquals("byok_key_rejected", (byokRejected as ProvidedInferenceException.Upstream).code)

            val credentialMissing = errorOf(false, "credential_not_found")
            assertTrue(credentialMissing is ProvidedInferenceException.Upstream, "$credentialMissing")
            assertEquals("credential_not_found", (credentialMissing as ProvidedInferenceException.Upstream).code)
        }

    @Test
    fun `malformed and unknown lines are skipped without crashing the turn`() =
        runTest {
            val state = GatewaySseParser.SseState()
            val terminal =
                parser.processSseLine("not a data line", state, {}, {})
            assertEquals(false, terminal)
            state.feed(
                "event: text_delta",
                "data: not-json",
                data("""{"type":"something_future","text":"ignored"}"""),
                data("""{"noType":true}"""),
                data("""{"type":"text_delta","text":"ok"}"""),
                data("""{"type":"done","finishReason":"stop"}"""),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }

            assertEquals("ok", result.assistantText)
            assertEquals(AgentFinishReason.Stop, result.finishReason)
        }

    @Test
    fun `error event message surfaces on the thrown Upstream error`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data(
                    """{"type":"error","code":"byok_upstream_error","message":"model exploded upstream"}""",
                ),
            )

            val thrown =
                runCatching {
                    with(parser) { state.toResult(includeProvidedOnlyCodes = false) }
                }.exceptionOrNull()

            assertTrue(thrown is ProvidedInferenceException.Upstream, "$thrown")
            val upstream = thrown as ProvidedInferenceException.Upstream
            assertEquals("byok_upstream_error", upstream.code)
            assertEquals("model exploded upstream", upstream.detail)
            assertTrue(upstream.message?.contains("model exploded upstream") == true, "${upstream.message}")
        }

    @Test
    fun `blank or missing error code falls back to the branch fallback code`() =
        runTest {
            suspend fun errorOf(
                includeProvidedOnlyCodes: Boolean,
                line: String,
            ): Throwable {
                val state = GatewaySseParser.SseState()
                state.feed(data(line))
                return runCatching {
                    with(parser) { state.toResult(includeProvidedOnlyCodes = includeProvidedOnlyCodes) }
                }.exceptionOrNull() ?: error("expected failure")
            }

            val blankProvided =
                errorOf(true, """{"type":"error","code":"  ","message":"boom"}""")
            assertTrue(blankProvided is ProvidedInferenceException.Upstream, "$blankProvided")
            assertEquals(
                "provided_upstream_error",
                (blankProvided as ProvidedInferenceException.Upstream).code,
            )

            val missingByok =
                errorOf(false, """{"type":"error","message":"boom"}""")
            assertTrue(missingByok is ProvidedInferenceException.Upstream, "$missingByok")
            assertEquals(
                "byok_upstream_error",
                (missingByok as ProvidedInferenceException.Upstream).code,
            )
        }

    @Test
    fun `unmatched final tool call appends instead of overwriting an unrelated delta`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(
                data("{\"type\":\"tool_call_delta\",\"index\":0,\"id\":\"c1\",\"name\":\"web_search\",\"argumentsDelta\":\"AAA\"}"),
                data("{\"type\":\"tool_call\",\"id\":\"c9\",\"name\":\"calc\",\"arguments\":\"{}\"}"),
                data("{\"type\":\"done\",\"finishReason\":\"tool_use\"}"),
            )

            val result = with(parser) { state.toResult(includeProvidedOnlyCodes = true) }

            assertEquals(listOf("web_search", "calc"), result.toolCalls.map { it.name })
            assertEquals("c1", result.toolCalls[0].id)
            assertEquals("AAA", result.toolCalls[0].argumentsJson)
            assertEquals("c9", result.toolCalls[1].id)
        }

    @Test
    fun `EOF before the done event throws StreamEndedUnexpectedly`() =
        runTest {
            val state = GatewaySseParser.SseState()
            state.feed(data("""{"type":"text_delta","text":"partial"}"""))

            val thrown =
                runCatching {
                    with(parser) { state.toResult(includeProvidedOnlyCodes = true) }
                }.exceptionOrNull()

            assertTrue(thrown is ProvidedInferenceException.StreamEndedUnexpectedly, "$thrown")
        }
}
