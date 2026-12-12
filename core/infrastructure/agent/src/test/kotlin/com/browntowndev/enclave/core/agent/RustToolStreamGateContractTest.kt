package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentLoopToolCallFormat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * TOOL-PARSE-002 K-01, K-02 — JNI contract for [RustToolStreamGate].
 */
class RustToolStreamGateContractTest {
    private val gatePort = RustToolStreamGate()

    companion object {
        @JvmStatic
        @BeforeAll
        fun loadAgentCoreLibrary() {
            RustToolParserTestLibrary.loadAgentCoreLibrary()
        }
    }

    private val dsmlSample =
        """
        <|DSML|tool_calls><|DSML|invoke name="web_search">
        <|DSML|parameter name="query" string="true">kotlin</|DSML|parameter>
        </|DSML|invoke></|DSML|tool_calls>
        """.trimIndent()

    @Test
    fun k01ChunkedDsmlNeverEmittedViaPort() {
        val handle = gatePort.create(allowToolCall = true, toolCallFormat = AgentLoopToolCallFormat.DSML)
        var emitted = ""
        dsmlSample.chunked(17).forEach { chunk ->
            emitted += gatePort.push(handle, chunk).emittedPrefix
        }
        val finish = gatePort.finish(handle, hasNativeToolCalls = false)
        assertEquals("", emitted, "K-01 emitted prefix")
        assertEquals("", finish.trailingFlush, "K-01 trailing_flush")
        assertTrue(finish.hasToolMarker, "K-01 has_tool_marker")
    }

    @Test
    fun k03HasToolMarkupReflectsBufferedEnvelopeWithoutFinishing() {
        val handle = gatePort.create(allowToolCall = true, toolCallFormat = AgentLoopToolCallFormat.DSML)
        gatePort.push(handle, dsmlSample)
        assertTrue(gatePort.hasToolMarkup(handle), "K-03 hasToolMarkup")
    }

    @Test
    fun k02BufferedTextRetainsFullDsmlSample() {
        val handle = gatePort.create(allowToolCall = true, toolCallFormat = AgentLoopToolCallFormat.DSML)
        gatePort.push(handle, dsmlSample)
        assertEquals(dsmlSample, gatePort.bufferedText(handle), "K-02 bufferedText")
    }

    @Test
    fun bracketArrayLowercaseSentinelIsHeld() {
        val sample = """[tool_calls] [{"name":"web_search","arguments":{"query":"q"}}]"""
        val handle = gatePort.create(allowToolCall = true, toolCallFormat = AgentLoopToolCallFormat.BRACKET_ARRAY)
        val emitted = gatePort.push(handle, sample).emittedPrefix
        val finish = gatePort.finish(handle, hasNativeToolCalls = false)
        assertEquals("", emitted, "lowercase [tool_calls] emitted prefix")
        assertEquals("", finish.trailingFlush, "lowercase [tool_calls] trailing_flush")
        assertTrue(finish.hasToolMarker, "lowercase [tool_calls] has_tool_marker")
    }
}
