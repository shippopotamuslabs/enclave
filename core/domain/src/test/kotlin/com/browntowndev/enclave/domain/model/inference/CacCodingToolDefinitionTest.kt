package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacCodingToolDefinitionTest {
    private val codingTools = ToolDefinition.CODING_TOOLS

    @Test
    fun `all twelve coding tools are registered in ALL_TOOLS`() {
        codingTools.forEach { tool ->
            assertEquals(tool, ToolDefinition.ALL_TOOLS.find { it.name == tool.name }, "${tool.name} should be in ALL_TOOLS")
            assertEquals(tool, ToolDefinition.fromName(tool.name), "${tool.name} should resolve by name")
        }
        assertEquals(12, codingTools.distinctBy { it.name }.size)
    }

    @Test
    fun `coding tools carry unique non-empty catalog aliases`() {
        codingTools.forEach { tool ->
            assertTrue(tool.catalogAliases.isNotEmpty(), "${tool.name} catalog aliases")
            assertEquals(tool.catalogAliases, tool.catalogEntry().catalogAliases, "${tool.name} entry aliases")
        }

        // Shared domain validation (also used fail-fast by FFI catalog
        // generation): normalized aliases must be unique across the generated
        // scope and never collide with a tool name. Raw uniqueness below is
        // stricter (it also rejects a same-tool duplicate alias).
        ToolCatalogAliases.validateAliasCollisions(ToolDefinition.ALL_GENERATED_TOOLS)

        val aliases = ToolDefinition.ALL_GENERATED_TOOLS.flatMap { tool -> tool.catalogAliases }
        assertEquals(aliases.size, aliases.toSet().size, "catalog aliases unique across generated scope")

        val familyAliases = codingTools.flatMap { it.catalogAliases }
        assertEquals(familyAliases.size, familyAliases.toSet().size, "coding family aliases unique")
    }

    @Test
    fun `coding tools carry the coding category tag`() {
        codingTools.forEach { tool ->
            assertEquals(listOf(ToolCategory.CODING), tool.categories, "${tool.name} categories")
            assertEquals(listOf("coding"), tool.catalogEntry().categoryTags, "${tool.name} catalog tags")
        }
    }

    @Test
    fun `coding tool schemas are well-formed and never expose a session id`() {
        codingTools.forEach { tool ->
            val schema = Json.parseToJsonElement(tool.parametersJson).jsonObject
            val properties = schema["properties"]!!.jsonObject
            assertFalse(properties.containsKey("session_id"), "${tool.name} schema must not declare session_id")
            assertFalse(properties.containsKey("chat_id"), "${tool.name} schema must not declare chat_id")
        }

        val runSchema = Json.parseToJsonElement(ToolDefinition.RUN_COMMAND.parametersJson).jsonObject
        val runProperties = runSchema["properties"]!!.jsonObject
        assertEquals(setOf("command", "timeout_ms", "background"), runProperties.keys)
        val required = runSchema["required"]?.jsonArray.orEmpty().map { it.jsonPrimitive.contentOrNull }
        assertEquals(listOf("command"), required)

        val readProperties =
            Json.parseToJsonElement(ToolDefinition.READ_FILE.parametersJson).jsonObject["properties"]!!.jsonObject
        assertEquals(setOf("path", "start_line", "max_lines"), readProperties.keys)

        val todosProperties =
            Json.parseToJsonElement(ToolDefinition.SET_CODING_TODOS.parametersJson).jsonObject["properties"]!!.jsonObject
        assertEquals(setOf("todos"), todosProperties.keys)

        val listProperties =
            Json.parseToJsonElement(ToolDefinition.LIST_PROCESSES.parametersJson).jsonObject["properties"]!!.jsonObject
        assertTrue(listProperties.isEmpty(), "list_processes takes no arguments")

        val environmentsProperties =
            Json.parseToJsonElement(ToolDefinition.LIST_CODING_ENVIRONMENTS.parametersJson).jsonObject["properties"]!!.jsonObject
        assertTrue(environmentsProperties.isEmpty(), "list_coding_environments takes no arguments")
    }

    @Test
    fun `definitions carry repairs and spill policies formerly in semantics JSON`() {
        fun aliasesOf(toolName: String): Map<String, String> =
            ToolDefinition
                .fromName(toolName)!!
                .argumentRepairs.aliases
                .associate { it.alias to it.canonical }

        assertEquals("environment", aliasesOf("start_coding_session")["env"])
        assertEquals("project", aliasesOf("start_coding_session")["repo"])
        assertEquals("timeout_ms", aliasesOf("run_command")["timeout"])
        assertEquals("path", aliasesOf("read_file")["file_path"])
        assertEquals("path", aliasesOf("write_file")["file_path"])
        assertEquals("path", aliasesOf("edit_file")["file_path"])
        assertEquals("process_id", aliasesOf("read_process_log")["processId"])
        assertEquals("process_id", aliasesOf("kill_process")["processId"])
        // ENC-396 evaluation: camelCase slips have no generic engine repair for
        // argument keys, so every snake_case coding param carries an alias.
        assertEquals("timeout_ms", aliasesOf("run_command")["timeoutMs"])
        assertEquals("start_line", aliasesOf("read_file")["startLine"])
        assertEquals("max_lines", aliasesOf("read_file")["maxLines"])
        assertEquals("old_text", aliasesOf("edit_file")["oldText"])
        assertEquals("new_text", aliasesOf("edit_file")["newText"])

        listOf("run_command", "read_process_log", "read_file").forEach { toolName ->
            val policy = ToolDefinition.fromName(toolName)!!.resultPolicy!!
            assertTrue(policy.spillStoredCopyOnly, "$toolName spill")
            assertFalse(policy.skipResultTruncation, "$toolName truncation")
            assertFalse(policy.preserveInMicroCompaction, "$toolName compaction")
        }

        // Schema property order is declaration order (canonical shapes derive from it).
        assertEquals(
            listOf("command", "timeout_ms", "background"),
            ToolDefinition.RUN_COMMAND.schema.properties.keys
                .toList(),
        )
        assertEquals(
            listOf("path", "old_text", "new_text"),
            ToolDefinition.EDIT_FILE.schema.properties.keys
                .toList(),
        )
        assertEquals(
            emptyList<String>(),
            ToolDefinition.LIST_PROCESSES.schema.properties.keys
                .toList(),
        )
    }

    // ENC-974 — canonical coding-family set, presence predicate, and expansion
    // policy in ToolDefinition (single domain source; no consumer re-derives).

    @Test
    fun `coding tool name set mirrors the ordered family names`() {
        assertEquals(ToolDefinition.CODING_TOOL_NAMES.toSet(), ToolDefinition.CODING_TOOL_NAME_SET)
        assertEquals(ToolDefinition.CODING_TOOL_NAMES, ToolDefinition.CODING_TOOL_NAME_SET.toList())
        assertEquals(12, ToolDefinition.CODING_TOOL_NAME_SET.size)
    }

    @Test
    fun `hasCodingFamily is true for any family member and false otherwise`() {
        assertTrue(ToolDefinition.hasCodingFamily(listOf(ToolDefinition.START_CODING_SESSION.name)))
        assertTrue(ToolDefinition.hasCodingFamily(listOf(ToolDefinition.RUN_COMMAND.name)))
        assertTrue(ToolDefinition.hasCodingFamily(listOf("web_search", ToolDefinition.KILL_PROCESS.name)))
        assertTrue(ToolDefinition.hasCodingFamily(ToolDefinition.CODING_TOOL_NAME_SET))
        assertFalse(ToolDefinition.hasCodingFamily(listOf("web_search", "append_blocks")))
        assertFalse(ToolDefinition.hasCodingFamily(emptyList()))
    }

    @Test
    fun `expandCodingFamily expands a single coding discovery to the full family`() {
        assertEquals(
            ToolDefinition.CODING_TOOL_NAMES,
            ToolDefinition.expandCodingFamily(listOf(ToolDefinition.START_CODING_SESSION.name)),
        )
        val fromRun = ToolDefinition.expandCodingFamily(listOf(ToolDefinition.RUN_COMMAND.name))
        assertEquals(ToolDefinition.RUN_COMMAND.name, fromRun.first())
        assertEquals(
            ToolDefinition.CODING_TOOL_NAMES.filterNot { it == ToolDefinition.RUN_COMMAND.name },
            fromRun.drop(1),
        )
        assertEquals(ToolDefinition.CODING_TOOL_NAME_SET, fromRun.toSet())
    }

    @Test
    fun `expandCodingFamily keeps matched names first then remaining family in order`() {
        val expanded =
            ToolDefinition.expandCodingFamily(
                listOf(ToolDefinition.RUN_COMMAND.name, ToolDefinition.START_CODING_SESSION.name),
            )
        assertEquals(ToolDefinition.RUN_COMMAND.name, expanded[0])
        assertEquals(ToolDefinition.START_CODING_SESSION.name, expanded[1])
        assertEquals(ToolDefinition.CODING_TOOL_NAME_SET, expanded.toSet())
        assertEquals(
            ToolDefinition.CODING_TOOL_NAMES.filterNot {
                it == ToolDefinition.RUN_COMMAND.name || it == ToolDefinition.START_CODING_SESSION.name
            },
            expanded.drop(2),
        )
    }

    @Test
    fun `expandCodingFamily passes non-coding activations through unchanged`() {
        val names = listOf("web_search", "append_blocks")
        assertEquals(names, ToolDefinition.expandCodingFamily(names))
        assertEquals(emptyList<String>(), ToolDefinition.expandCodingFamily(emptyList()))
    }

    @Test
    fun `expandCodingFamily is idempotent on the full family`() {
        val full = ToolDefinition.CODING_TOOL_NAMES
        assertEquals(full, ToolDefinition.expandCodingFamily(full))
        val once = ToolDefinition.expandCodingFamily(listOf(ToolDefinition.START_CODING_SESSION.name))
        assertEquals(once, ToolDefinition.expandCodingFamily(once))
    }
}

class DocumentRoutingDescriptionTest {
    @org.junit.jupiter.api.Test
    fun startArtifact_isScopedAsOfflineFallback() {
        val description = ToolDefinition.START_ARTIFACT.description

        org.junit.jupiter.api.Assertions.assertTrue(description.contains("offline fallback"))
        org.junit.jupiter.api.Assertions.assertFalse(
            description.contains("Use when they ask to make or write a document, report, plan, PDF, or Word file"),
        )
    }

    @org.junit.jupiter.api.Test
    fun startArtifact_neverClaimsAllDocumentRequests() {
        val description = ToolDefinition.START_ARTIFACT.description

        org.junit.jupiter.api.Assertions.assertTrue(
            description.contains("only when no coding tools are available"),
        )
    }

    @org.junit.jupiter.api.Test
    fun startCodingSession_pointsAtCuratedDocumentEnvironments() {
        val description = ToolDefinition.START_CODING_SESSION.description

        org.junit.jupiter.api.Assertions.assertTrue(description.contains("python-documents-data"))
        org.junit.jupiter.api.Assertions.assertTrue(description.contains("node-typescript"))
        org.junit.jupiter.api.Assertions.assertTrue(description.contains("outbox"))
    }
}
