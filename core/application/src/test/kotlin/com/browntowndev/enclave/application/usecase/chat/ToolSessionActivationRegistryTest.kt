package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.expandCodingFamily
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

    // The registry is policy-free: ENC-974 family expansion lives in
    // ToolDefinition.expandCodingFamily, applied by SearchToolsHostCoordinator
    // (pinned in SearchToolsHostCoordinatorTest). Coding names activate here
    // like any other name — no expansion, no special-casing.

    @Test
    fun applySearchActivations_coding_name_activates_without_expansion() {
        val monotonic = FakeMonotonicToolActivationPort()
        val registry = ToolSessionActivationRegistry(monotonicToolActivation = monotonic)
        registry.seedTurn(listOf("tool_discovery_tool"))

        registry.applySearchActivations(
            listOf(ToolDefinition.START_CODING_SESSION.name),
            ChatId("chat-coding"),
        )

        assertEquals(
            listOf("tool_discovery_tool", ToolDefinition.START_CODING_SESSION.name),
            registry.orderedActiveNames(),
        )
        assertEquals(
            setOf(ToolDefinition.START_CODING_SESSION.name),
            monotonic.activatedNames(ChatId("chat-coding")),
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
