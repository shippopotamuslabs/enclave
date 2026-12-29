package com.browntowndev.enclave.core.infrastructure.data.toolsearch

import com.browntowndev.enclave.application.usecase.chat.ToolSearchCatalogBuilder
import com.browntowndev.enclave.core.infrastructure.toolsearch.ToolSearchResolverCore
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1318 Slice 4 invariants at the resolver boundary:
 * - Family and prerequisite expansion happens BEFORE payload rendering, so
 *   `activated_tools`, `tools[]` (full schemas), and `activatedToolNames` are
 *   always identical by construction.
 * - Extension/MCP discovery still works alongside already-active built-in tools.
 */
class ToolSearchSeamCollapseTest {
    private val resolver = ToolSearchResolverCore()
    private val embeddingEngine = FakeEmbeddingEngine()

    @Test
    fun `coding discovery expands full family and prerequisites before rendering payload`() =
        runTest {
            val catalog =
                (ToolDefinition.CODING_TOOLS + ToolDefinition.LIBRARY_TOOLS_FOR_TEST)
                    .map { it.catalogEntry() }
            val index = ToolSearchCatalogBuilder.build(catalog, embeddingEngine)

            val result =
                resolver.resolve(
                    query = "start a remote coding session",
                    limit = 2,
                    toolCatalog = catalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    searchIndex = index,
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.SDK_NATIVE,
                )

            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val payloadActivated = json["activated_tools"]!!.jsonArray.map { it.jsonPrimitive.content }
            val payloadToolSchemas =
                json["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }

            assertEquals(result.activatedToolNames, payloadActivated)
            assertEquals(result.activatedToolNames, payloadToolSchemas)
            assertTrue(result.activatedToolNames.containsAll(ToolDefinition.CODING_TOOL_NAME_SET))
            assertTrue(ToolDefinition.LIST_CODING_ENVIRONMENTS.name in payloadToolSchemas)
            assertTrue(ToolDefinition.RUN_COMMAND.name in payloadToolSchemas)
            assertTrue(ToolDefinition.START_CODING_SESSION.name in payloadToolSchemas)
        }

    @Test
    fun `extension MCP discovery works when built-in tools are already active`() =
        runTest {
            val extension =
                ToolCatalogEntry(
                    name = "mcp_jira_create_issue",
                    description = "Create a Jira issue in an external project tracker.",
                    disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
                )
            val catalog =
                listOf(ToolDefinition.WEB_SEARCH.catalogEntry()) +
                    ToolDefinition.CODING_TOOLS.map { it.catalogEntry() } +
                    extension
            val index = ToolSearchCatalogBuilder.build(catalog, embeddingEngine)
            val activeBuiltIns = listOf(ToolDefinition.WEB_SEARCH) + ToolDefinition.CODING_TOOLS

            val result =
                resolver.resolve(
                    query = "create a Jira issue",
                    limit = 5,
                    toolCatalog = catalog,
                    activeTools = activeBuiltIns,
                    searchIndex = index,
                    embeddingEngine = embeddingEngine,
                    strategy = ToolCallStrategy.SDK_NATIVE,
                )

            val json = Json.parseToJsonElement(result.resultJson).jsonObject
            val payloadActivated = json["activated_tools"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(listOf("mcp_jira_create_issue"), result.activatedToolNames)
            assertEquals(listOf("mcp_jira_create_issue"), payloadActivated)
            assertFalse(result.activatedToolNames.any { it in ToolDefinition.CODING_TOOL_NAME_SET })
        }

    private companion object {
        val ToolDefinition.Companion.LIBRARY_TOOLS_FOR_TEST: List<ToolDefinition>
            get() =
                listOf(
                    ToolDefinition.SEARCH_LIBRARY,
                    ToolDefinition.LIST_LIBRARY_DOCUMENTS,
                    ToolDefinition.ATTACH_LIBRARY_DOCUMENT,
                )
    }
}
