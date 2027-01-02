package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SearchToolsHostCoordinatorTest {
    @Test
    fun executeFromArguments_resolves_search_and_updates_registry() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val coordinator = SearchToolsHostCoordinator(embeddingEngine, FakeToolSearchResolverPort())
            val registry = ToolSessionActivationRegistry()
            registry.seedTurn(listOf(ToolDefinition.SEARCH_TOOLS.name))

            val result =
                coordinator.executeFromArguments(
                    argumentsJson = """{"capability":"append_sections","limit":"3"}""",
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activationRegistry = registry,
                    providedIndex = ToolSearchTestFixtures.searchIndex(),
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                    chatId = null,
                )

            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            assertEquals("ok", json["status"]?.jsonPrimitive?.content)
            assertTrue(result.activatedToolNames.contains("append_sections"))
            assertEquals(
                listOf("tool_discovery_tool", "append_sections"),
                registry.orderedActiveNames(),
            )
        }

    @Test
    fun execute_persists_activations_to_monotonic_when_chat_id_set() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val monotonic = FakeMonotonicToolActivationPort()
            val registry =
                ToolSessionActivationRegistry(monotonicToolActivation = monotonic)
            registry.seedTurn(listOf(ToolDefinition.SEARCH_TOOLS.name))
            // Scripted resolver result: search behavior itself is pinned by
            // ToolSearchResolverCoreTest in :core:infrastructure:data (ENC-694).
            val toolSearchResolver =
                FakeToolSearchResolverPort().apply {
                    resultOverride =
                        ToolSearchResult(
                            resultJson =
                                """{"status":"ok","query":"document writing","matches":[],"activated_tools":["append_sections"],"already_active_tools":[],"tools":[]}""",
                            activatedToolNames = listOf("append_sections"),
                        )
                }
            val coordinator = SearchToolsHostCoordinator(embeddingEngine, toolSearchResolver)

            coordinator.execute(
                SearchToolsHostInput(
                    query = "document writing",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activationRegistry = registry,
                    providedIndex = ToolSearchTestFixtures.searchIndex(),
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                    chatId = ChatId("chat-coordinator"),
                ),
            )

            assertTrue(
                "append_sections" in monotonic.activatedNames(ChatId("chat-coordinator")),
                monotonic.activatedNames(ChatId("chat-coordinator")).toString(),
            )
        }

    @Test
    fun inputFrom_parses_arguments_json() {
        val registry = ToolSessionActivationRegistry()
        val input =
            SearchToolsHostCoordinator.inputFrom(
                argumentsJson = """{"capability":"read_context","limit":"2"}""",
                toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                activationRegistry = registry,
                providedIndex = null,
                strategy = ToolCallStrategy.LITE_RT_NATIVE,
                chatId = ChatId("c1"),
            )

        assertEquals("read_context", input.query)
        assertEquals(2, input.limit)
        assertEquals(ChatId("c1"), input.chatId)
    }

    @Test
    fun inputFrom_parses_capability_key() {
        val registry = ToolSessionActivationRegistry()
        val input =
            SearchToolsHostCoordinator.inputFrom(
                argumentsJson = """{"capability":"send email","limit":"2"}""",
                toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                activationRegistry = registry,
                providedIndex = null,
                strategy = ToolCallStrategy.LITE_RT_NATIVE,
                chatId = ChatId("c2"),
            )

        assertEquals("send email", input.query)
        assertEquals(2, input.limit)
    }

    @Test
    fun inputFrom_rejects_legacy_query_key() {
        val registry = ToolSessionActivationRegistry()
        val input =
            SearchToolsHostCoordinator.inputFrom(
                argumentsJson = """{"query":"send email","limit":"1"}""",
                toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                activationRegistry = registry,
                providedIndex = null,
                strategy = ToolCallStrategy.LITE_RT_NATIVE,
                chatId = ChatId("c3"),
            )

        assertEquals("", input.query)
        assertEquals(1, input.limit)
    }

    // ENC-974 — family expansion policy lives at the coordinator seam: the
    // registry is generic, so discovery results are expanded here before
    // they reach it. Both host loops (RustLoop, LiteRT) funnel through this
    // coordinator, so these tests pin the end state for every host path.

    private fun coordinatorActivating(activatedNames: List<String>): SearchToolsHostCoordinator {
        val resolver =
            FakeToolSearchResolverPort().apply {
                resultOverride =
                    ToolSearchResult(
                        resultJson = """{"status":"ok","query":"coding","matches":[],"activated_tools":["""
                            + activatedNames.joinToString(",") { "\"$it\"" } + """]""",
                        activatedToolNames = activatedNames,
                    )
            }
        return SearchToolsHostCoordinator(FakeEmbeddingEngine(), resolver)
    }

    private suspend fun executeDiscovery(
        coordinator: SearchToolsHostCoordinator,
        registry: ToolSessionActivationRegistry,
        chatId: ChatId?,
    ) = coordinator.execute(
        SearchToolsHostInput(
            query = "coding",
            limit = 5,
            toolCatalog = ToolSearchTestFixtures.bm25Catalog,
            activationRegistry = registry,
            providedIndex = ToolSearchTestFixtures.searchIndex(),
            strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
            chatId = chatId,
        ),
    )

    @Test
    fun execute_start_coding_discovery_activates_and_persists_full_family() =
        runTest {
            val monotonic = FakeMonotonicToolActivationPort()
            val registry = ToolSessionActivationRegistry(monotonicToolActivation = monotonic)
            registry.seedTurn(listOf(ToolDefinition.SEARCH_TOOLS.name))
            val coordinator = coordinatorActivating(listOf(ToolDefinition.START_CODING_SESSION.name))

            executeDiscovery(coordinator, registry, ChatId("chat-coding"))

            assertEquals(
                listOf(ToolDefinition.SEARCH_TOOLS.name) + ToolDefinition.CODING_TOOL_NAMES,
                registry.orderedActiveNames(),
                "discovering start_coding_session must activate all 13 coding tools",
            )
            assertEquals(
                ToolDefinition.CODING_TOOL_NAME_SET,
                monotonic.activatedNames(ChatId("chat-coding")),
                "expanded family must persist through the monotonic port",
            )
            assertEquals(13, ToolDefinition.CODING_TOOL_NAME_SET.size)
        }

    @Test
    fun execute_coding_expansion_keeps_matched_names_first() =
        runTest {
            val registry = ToolSessionActivationRegistry()
            registry.seedTurn(listOf(ToolDefinition.SEARCH_TOOLS.name))
            val coordinator =
                coordinatorActivating(
                    listOf(ToolDefinition.RUN_COMMAND.name, ToolDefinition.START_CODING_SESSION.name),
                )

            executeDiscovery(coordinator, registry, null)

            val names = registry.orderedActiveNames()
            assertEquals(ToolDefinition.RUN_COMMAND.name, names[1])
            assertEquals(ToolDefinition.START_CODING_SESSION.name, names[2])
            assertEquals(
                ToolDefinition.CODING_TOOL_NAME_SET,
                names.drop(1).toSet(),
                "all 12 coding names active after expansion",
            )
        }

    @Test
    fun execute_coding_expansion_does_not_truncate_behind_preloaded_prefix() =
        runTest {
            val registry = ToolSessionActivationRegistry()
            val preload = (1..10).map { "preload_$it" }
            registry.seedTurn(preload)
            val coordinator = coordinatorActivating(listOf(ToolDefinition.START_CODING_SESSION.name))

            executeDiscovery(coordinator, registry, null)

            val names = registry.orderedActiveNames()
            assertEquals(preload.size + ToolDefinition.CODING_TOOL_NAME_SET.size, names.size)
            assertEquals(preload, names.take(preload.size))
            assertEquals(
                ToolDefinition.START_CODING_SESSION.name,
                names[preload.size],
                "start_coding_session must stay first: $names",
            )
            assertTrue(names.containsAll(ToolDefinition.CODING_TOOL_NAME_SET))
        }

    // ENC-1474: a not-ready embedding engine must not escape the resolver
    // when the index carries no embeddings (BM25-only degrade) or when a
    // stale provided index still has them; weak-BM25 queries keep their
    // BM25 matches instead of throwing.
    @Test
    fun execute_not_ready_engine_with_empty_embeddings_returns_bm25_matches() =
        runTest {
            val (result, embeddingEngine) =
                executeWithNotReadyEngine(ToolSearchTestFixtures.searchIndex(embeddings = emptyMap()))

            assertBm25DegradeResult(result)
            assertTrue(embeddingEngine.queries.isEmpty(), "no query embedding attempted: ${embeddingEngine.queries}")
        }

    @Test
    fun execute_not_ready_engine_with_stale_embeddings_returns_bm25_matches() =
        runTest {
            val (result, _) = executeWithNotReadyEngine(ToolSearchTestFixtures.searchIndex())

            assertBm25DegradeResult(result)
        }

    private fun assertBm25DegradeResult(result: ToolSearchResult) {
        val json = Json.parseToJsonElement(result.resultJson).jsonObject
        val matches = json["matches"]?.jsonArray.orEmpty()
        assertEquals("ok", json["status"]?.jsonPrimitive?.content)
        assertTrue(matches.isNotEmpty(), "BM25 matches survive the degrade: ${result.resultJson}")
        assertEquals("bm25", matches.first().jsonObject["match_method"]?.jsonPrimitive?.content)
    }

    private suspend fun executeWithNotReadyEngine(
        providedIndex: com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot,
    ): Pair<ToolSearchResult, FakeEmbeddingEngine> {
        val embeddingEngine =
            FakeEmbeddingEngine().apply {
                failure = EmbeddingModelNotReadyException("model not ready")
            }
        val coordinator = SearchToolsHostCoordinator(embeddingEngine, FakeToolSearchResolverPort())
        val registry = ToolSessionActivationRegistry()
        registry.seedTurn(listOf(ToolDefinition.SEARCH_TOOLS.name))
        val result =
            coordinator.execute(
                SearchToolsHostInput(
                    query = "the",
                    limit = 5,
                    toolCatalog = ToolSearchTestFixtures.bm25Catalog,
                    activationRegistry = registry,
                    providedIndex = providedIndex,
                    strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                    chatId = null,
                ),
            )
        return result to embeddingEngine
    }

    @Test
    fun execute_extension_discovery_does_not_expand() =
        runTest {
            val monotonic = FakeMonotonicToolActivationPort()
            val registry = ToolSessionActivationRegistry(monotonicToolActivation = monotonic)
            registry.seedTurn(listOf(ToolDefinition.SEARCH_TOOLS.name))
            val coordinator = coordinatorActivating(listOf("mcp_ext_tool"))

            executeDiscovery(coordinator, registry, ChatId("chat-plain"))

            assertEquals(
                listOf(ToolDefinition.SEARCH_TOOLS.name, "mcp_ext_tool"),
                registry.orderedActiveNames(),
            )
            assertEquals(setOf("mcp_ext_tool"), monotonic.activatedNames(ChatId("chat-plain")))
        }
}
