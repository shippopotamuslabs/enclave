package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolSessionActivationRegistryTest {
    @Test
    fun seedTurn_replaces_registry() {
        val registry = ToolSessionActivationRegistry()
        registry.seedTurn(listOf("tool_discovery_tool", "web_search"))
        registry.applySearchActivations(listOf("append_blocks"), chatId = null)
        registry.seedTurn(listOf("tool_discovery_tool"))
        assertEquals(listOf("tool_discovery_tool"), registry.orderedActiveNames())
    }

    @Test
    fun applySearchActivations_appends_and_persists_monotonic() {
        val monotonic = FakeMonotonicToolActivationPort()
        var searchCallbackCount = 0
        val registry =
            ToolSessionActivationRegistry(
                monotonicToolActivation = monotonic,
                onSearchDiscoveredNewTools = { searchCallbackCount++ },
            )
        registry.seedTurn(listOf("tool_discovery_tool"))
        registry.applySearchActivations(listOf("append_blocks"), ChatId("chat-1"))

        assertEquals(
            listOf("tool_discovery_tool", "append_blocks"),
            registry.orderedActiveNames(),
        )
        assertEquals(setOf("append_blocks"), monotonic.activatedNames(ChatId("chat-1")))
        assertEquals(1, searchCallbackCount)
    }

    @Test
    fun applySearchActivations_is_thread_safe_under_parallel_calls() =
        runTest {
            val registry = ToolSessionActivationRegistry()
            registry.seedTurn(listOf("tool_discovery_tool"))

            coroutineScope {
                List(16) { index ->
                    async(Dispatchers.Default) {
                        registry.applySearchActivations(listOf("tool_$index"), chatId = null)
                    }
                }.awaitAll()
            }

            val names = registry.orderedActiveNames()
            assertEquals(ToolSearchThresholds.MAX_ACTIVATED_TOOLS_PER_SESSION, names.size)
            assertEquals("tool_discovery_tool", names.first())
            assertTrue(names.drop(1).all { it.startsWith("tool_") })
            assertEquals(names.size, names.toSet().size)
        }

    @Test
    fun applySearchActivations_respects_session_cap() {
        val registry = ToolSessionActivationRegistry()
        registry.seedTurn(emptyList())
        registry.applySearchActivations((1..30).map { "tool_$it" }, chatId = null)
        assertEquals(ToolSearchThresholds.MAX_ACTIVATED_TOOLS_PER_SESSION, registry.orderedActiveNames().size)
    }

    // ENC-974 — whole-family expansion on any coding discovery

    @Test
    fun applySearchActivations_coding_discovery_expands_to_full_family() {
        val monotonic = FakeMonotonicToolActivationPort()
        val registry = ToolSessionActivationRegistry(monotonicToolActivation = monotonic)
        registry.seedTurn(listOf("tool_discovery_tool"))

        registry.applySearchActivations(
            listOf(ToolDefinition.START_CODING_SESSION.name),
            ChatId("chat-coding"),
        )

        assertEquals(
            listOf("tool_discovery_tool") + ToolDefinition.CODING_TOOL_NAMES,
            registry.orderedActiveNames(),
        )
        assertEquals(
            ToolDefinition.CODING_TOOL_NAMES.toSet(),
            monotonic.activatedNames(ChatId("chat-coding")),
            "expanded family must persist through the monotonic port",
        )
    }

    @Test
    fun applySearchActivations_coding_expansion_keeps_matched_names_first() {
        val registry = ToolSessionActivationRegistry()
        registry.seedTurn(listOf("tool_discovery_tool"))

        registry.applySearchActivations(
            listOf(ToolDefinition.RUN_COMMAND.name, ToolDefinition.START_CODING_SESSION.name),
            chatId = null,
        )

        val names = registry.orderedActiveNames()
        assertEquals(ToolDefinition.RUN_COMMAND.name, names[1])
        assertEquals(ToolDefinition.START_CODING_SESSION.name, names[2])
        assertEquals(
            ToolDefinition.CODING_TOOL_NAMES.toSet(),
            names.drop(1).toSet(),
            "all 11 coding names active after expansion",
        )
        assertEquals(11, ToolDefinition.CODING_TOOL_NAMES.size)
    }

    @Test
    fun applySearchActivations_coding_expansion_truncates_at_session_cap() {
        val registry = ToolSessionActivationRegistry()
        val preload = (1..10).map { "preload_$it" }
        registry.seedTurn(preload)

        registry.applySearchActivations(
            listOf(ToolDefinition.START_CODING_SESSION.name),
            chatId = null,
        )

        val names = registry.orderedActiveNames()
        assertEquals(ToolSearchThresholds.MAX_ACTIVATED_TOOLS_PER_SESSION, names.size)
        assertTrue(
            ToolDefinition.START_CODING_SESSION.name in names,
            "start_coding_session (matched first) must survive truncation: $names",
        )
    }

    @Test
    fun applySearchActivations_non_coding_does_not_expand() {
        val registry = ToolSessionActivationRegistry()
        registry.seedTurn(listOf("tool_discovery_tool"))

        registry.applySearchActivations(listOf("web_search", "append_blocks"), chatId = null)

        assertEquals(
            listOf("tool_discovery_tool", "web_search", "append_blocks"),
            registry.orderedActiveNames(),
        )
    }

    @Test
    fun applySearchActivations_no_op_when_empty() {
        var changed = false
        val registry =
            ToolSessionActivationRegistry(
                onSearchDiscoveredNewTools = { changed = true },
            )
        registry.seedTurn(listOf("tool_discovery_tool"))
        registry.applySearchActivations(emptyList(), chatId = null)
        assertFalse(changed)
    }
}
