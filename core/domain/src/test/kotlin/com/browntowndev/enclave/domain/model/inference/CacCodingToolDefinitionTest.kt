package com.browntowndev.enclave.domain.model.inference

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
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
        assertEquals(setOf("path"), readProperties.keys)

        val todosProperties =
            Json.parseToJsonElement(ToolDefinition.SET_CODING_TODOS.parametersJson).jsonObject["properties"]!!.jsonObject
        assertEquals(setOf("todos"), todosProperties.keys)

        val listProperties =
            Json.parseToJsonElement(ToolDefinition.LIST_PROCESSES.parametersJson).jsonObject["properties"]!!.jsonObject
        assertTrue(listProperties.isEmpty(), "list_processes takes no arguments")
    }

    @Test
    fun `semantics json covers canonical shapes repairs and spill policies`() {
        val semantics = loadSemanticsJson()
        val codingNames = codingTools.map { it.name }.toSet()

        val shapeNames =
            semantics["canonical_shapes"]!!.jsonArray.map { it.jsonObject["tool_name"]!!.jsonPrimitive.contentOrNull }
        assertTrue(shapeNames.containsAll(codingNames), "canonical_shapes should cover all coding tools: $shapeNames")

        val repairsByTool =
            semantics["argument_repairs"]!!.jsonArray.associate { entry ->
                val obj = entry.jsonObject
                val toolName = obj["tool_name"]!!.jsonPrimitive.contentOrNull!!
                val aliases =
                    obj["aliases"]!!.jsonArray.map { alias ->
                        val aliasObj = alias.jsonObject
                        aliasObj["alias"]!!.jsonPrimitive.contentOrNull!! to
                            aliasObj["canonical"]!!.jsonPrimitive.contentOrNull!!
                    }
                toolName to aliases.toMap()
            }
        assertEquals("environment", repairsByTool["start_coding_session"]!!["env"])
        assertEquals("project", repairsByTool["start_coding_session"]!!["repo"])
        assertEquals("timeout_ms", repairsByTool["run_command"]!!["timeout"])
        assertEquals("path", repairsByTool["read_file"]!!["file_path"])
        assertEquals("path", repairsByTool["write_file"]!!["file_path"])
        assertEquals("path", repairsByTool["edit_file"]!!["file_path"])
        assertEquals("process_id", repairsByTool["read_process_log"]!!["processId"])
        assertEquals("process_id", repairsByTool["kill_process"]!!["processId"])

        val policiesByTool =
            semantics["result_policies"]!!.jsonArray.associate { entry ->
                val obj = entry.jsonObject
                obj["tool_name"]!!.jsonPrimitive.contentOrNull!! to obj
            }
        listOf("run_command", "read_process_log", "read_file").forEach { toolName ->
            val policy = policiesByTool[toolName]!!
            assertEquals(true, policy["spill_stored_copy_only"]!!.jsonPrimitive.booleanOrNull, "$toolName spill")
            assertEquals(false, policy["skip_result_truncation"]!!.jsonPrimitive.booleanOrNull, "$toolName truncation")
            assertEquals(
                false,
                policy["preserve_in_micro_compaction"]!!.jsonPrimitive.booleanOrNull,
                "$toolName compaction",
            )
        }
    }

    private fun loadSemanticsJson(): JsonObject {
        val stream =
            javaClass.getResourceAsStream("/agent_loop_enclave_tool_semantics.json")
                ?: java.io.File("src/main/resources/agent_loop_enclave_tool_semantics.json").inputStream()
        return stream.bufferedReader().use { reader ->
            Json.parseToJsonElement(reader.readText()).jsonObject
        }
    }
}
