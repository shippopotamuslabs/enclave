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
    private val codingTools =
        listOf(
            ToolDefinition.START_CODING_SESSION,
            ToolDefinition.RUN_COMMAND,
            ToolDefinition.READ_FILE,
            ToolDefinition.WRITE_FILE,
            ToolDefinition.EDIT_FILE,
            ToolDefinition.LIST_PROCESSES,
            ToolDefinition.READ_PROCESS_LOG,
            ToolDefinition.KILL_PROCESS,
            ToolDefinition.CODING_SESSION_STATUS,
            ToolDefinition.SET_CODING_TODOS,
            ToolDefinition.STOP_CODING_SESSION,
        )

    @Test
    fun `all eleven coding tools are registered in ALL_TOOLS`() {
        codingTools.forEach { tool ->
            assertEquals(tool, ToolDefinition.ALL_TOOLS.find { it.name == tool.name }, "${tool.name} should be in ALL_TOOLS")
            assertEquals(tool, ToolDefinition.fromName(tool.name), "${tool.name} should resolve by name")
        }
        assertEquals(11, codingTools.distinctBy { it.name }.size)
    }

    @Test
    fun `coding tools carry unique non-empty catalog aliases`() {
        codingTools.forEach { tool ->
            assertTrue(tool.catalogAliases.isNotEmpty(), "${tool.name} catalog aliases")
            assertEquals(tool.catalogAliases, tool.catalogEntry().catalogAliases, "${tool.name} entry aliases")
        }

        // Mirrors FfiMappers.validateAliasCollisions: normalized aliases must be
        // unique across the generated scope and never collide with a tool name.
        fun normalize(value: String): String = value.lowercase().replace('-', '_').replace(' ', '_')

        val scope = ToolDefinition.ALL_GENERATED_TOOLS
        val names = scope.map { normalize(it.name) }.toSet()
        val aliases = scope.flatMap { tool -> tool.catalogAliases.map { normalize(it) } }
        assertEquals(aliases.size, aliases.toSet().size, "catalog aliases unique across generated scope")
        assertTrue(aliases.none { it in names }, "catalog alias collides with a tool name: $aliases")

        val familyAliases = codingTools.flatMap { it.catalogAliases }
        assertEquals(familyAliases.size, familyAliases.toSet().size, "coding family aliases unique")
    }

    @Test
    fun `coding tools carry the coding category tag`() {
        codingTools.forEach { tool ->
            assertEquals(listOf("coding"), ToolCategoryTags.forTool(tool.name), "${tool.name} category tags")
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
}
