package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolCallResultMatchingTest {
    private fun call(id: String) = AgentToolCall(callId = id, name = "web_search", argumentsJson = "{}")

    private fun result(
        id: String,
        json: String = "{}",
    ) = AgentToolResult(callId = id, resultJson = json, truncated = false, softFailure = false)

    @Test
    fun `results match by call id even when out of order`() {
        val pairs = matchToolResults(listOf(call("c1"), call("c2")), listOf(result("c2", "two"), result("c1", "one")))

        assertEquals(listOf("c1" to "one", "c2" to "two"), pairs.map { it.first.callId to it.second.resultJson })
    }

    @Test
    fun `blank call ids pair positionally instead of collapsing to one result`() {
        val pairs =
            matchToolResults(listOf(call(""), call("")), listOf(result("", "one"), result("", "two")))

        assertEquals(listOf("one", "two"), pairs.map { it.second.resultJson })
    }

    @Test
    fun `blank result ids pair positionally with named calls`() {
        val pairs =
            matchToolResults(listOf(call("c1"), call("c2")), listOf(result("", "one"), result("", "two")))

        assertEquals(listOf("one", "two"), pairs.map { it.second.resultJson })
    }

    @Test
    fun `duplicated call ids get distinct results in order`() {
        val pairs =
            matchToolResults(listOf(call("c1"), call("c1")), listOf(result("c1", "one"), result("c1", "two")))

        assertEquals(listOf("one", "two"), pairs.map { it.second.resultJson })
    }

    @Test
    fun `missing result becomes a synthetic soft failure for that call`() {
        val pairs = matchToolResults(listOf(call("c1"), call("c2")), listOf(result("c1", "one")))

        assertEquals("one", pairs[0].second.resultJson)
        assertTrue(pairs[1].second.softFailure)
        assertEquals("c2", pairs[1].second.callId)
        assertTrue(pairs[1].second.resultJson.contains("error"), pairs[1].second.resultJson)
    }
}
