package com.browntowndev.enclave.core.infrastructure.data.toolarguments

import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.model.inference.StartCodingSessionParams
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-396 argument-repair evaluation: slipped model argument keys (declared
 * aliases and camelCase spellings) decode to the canonical typed params for
 * every coding tool. The rename step is derived from each definition's own
 * argumentRepairs metadata — the same rules the Rust canonicalizer applies
 * via the FFI semantics bridge — then ToolArgumentsCodec.decode (the data
 * boundary) asserts the canonical result. Engine-side execution of the
 * rename is agent_core's test surface; metadata completeness and the codec
 * contract are pinned here.
 */
class CacArgumentRepairFixturesTest {
    private data class Fixture(
        val toolName: String,
        val slippedJson: String,
        val expected: ToolParameters,
    )

    private val fixtures =
        listOf(
            Fixture(
                ToolDefinition.START_CODING_SESSION.name,
                """{"env":"stratum","repo":"enclave"}""",
                StartCodingSessionParams(environment = "stratum", project = "enclave"),
            ),
            Fixture(
                ToolDefinition.RUN_COMMAND.name,
                """{"timeout":5000,"command":"ls","background":true}""",
                RunCommandParams(command = "ls", timeout_ms = 5_000L, background = true),
            ),
            Fixture(
                ToolDefinition.RUN_COMMAND.name,
                """{"timeoutMs":5000,"command":"ls"}""",
                RunCommandParams(command = "ls", timeout_ms = 5_000L),
            ),
            Fixture(
                ToolDefinition.READ_FILE.name,
                """{"file_path":"a.kt","start_line":5,"max_lines":20}""",
                ReadFileParams(path = "a.kt", start_line = 5, max_lines = 20),
            ),
            Fixture(
                ToolDefinition.READ_FILE.name,
                """{"path":"a.kt","startLine":5,"maxLines":20}""",
                ReadFileParams(path = "a.kt", start_line = 5, max_lines = 20),
            ),
            Fixture(
                ToolDefinition.WRITE_FILE.name,
                """{"file_path":"a.kt","content":"x"}""",
                WriteFileParams(path = "a.kt", content = "x"),
            ),
            Fixture(
                ToolDefinition.EDIT_FILE.name,
                """{"file_path":"a.kt","old_text":"x","new_text":"y"}""",
                EditFileParams(path = "a.kt", old_text = "x", new_text = "y"),
            ),
            Fixture(
                ToolDefinition.EDIT_FILE.name,
                """{"path":"a.kt","oldText":"x","newText":"y"}""",
                EditFileParams(path = "a.kt", old_text = "x", new_text = "y"),
            ),
            Fixture(
                ToolDefinition.READ_PROCESS_LOG.name,
                """{"processId":"p1","lines":50}""",
                ReadProcessLogParams(process_id = "p1", lines = 50),
            ),
            Fixture(
                ToolDefinition.KILL_PROCESS.name,
                """{"processId":"p1"}""",
                KillProcessParams(process_id = "p1"),
            ),
            Fixture(
                ToolDefinition.SET_CODING_TODOS.name,
                """{"todos":["one","two"]}""",
                SetCodingTodosParams(todos = listOf("one", "two")),
            ),
        )

    /** Tools whose params class is field-less: decode must still succeed by type. */
    private val emptyParamTools =
        listOf(
            ToolDefinition.LIST_PROCESSES.name to "{}",
            ToolDefinition.CODING_SESSION_STATUS.name to "{}",
            ToolDefinition.STOP_CODING_SESSION.name to "{}",
        )

    private fun applyDefinitionAliases(
        toolName: String,
        slippedJson: String,
    ): String {
        val definition = ToolDefinition.fromName(toolName)!!
        val fields = Json.parseToJsonElement(slippedJson).jsonObject.toMutableMap()
        definition.argumentRepairs.aliases.forEach { alias ->
            val value = fields.remove(alias.alias)
            if (value != null && alias.canonical !in fields) {
                fields[alias.canonical] = value
            }
        }
        return Json.encodeToString(JsonObject(fields))
    }

    @Test
    fun `slipped fixtures decode to canonical arguments`() {
        fixtures.forEach { fixture ->
            val decoded =
                ToolArgumentsCodec.decode(
                    fixture.toolName,
                    applyDefinitionAliases(fixture.toolName, fixture.slippedJson),
                )
            assertEquals(fixture.expected, decoded, fixture.toolName)
        }
        emptyParamTools.forEach { (toolName, json) ->
            val decoded = ToolArgumentsCodec.decode(toolName, json)
            val expectedClass = ToolDefinition.fromName(toolName)!!.parametersClass
            assertEquals(expectedClass, decoded::class, toolName)
        }
    }

    @Test
    fun `every coding repair alias is exercised by a fixture`() {
        val slippedKeysByTool =
            fixtures
                .groupBy { it.toolName }
                .mapValues { (_, toolFixtures) ->
                    toolFixtures.flatMapTo(mutableSetOf()) {
                        Json.parseToJsonElement(it.slippedJson).jsonObject.keys
                    }
                }
        CODING_TOOL_NAMES.forEach { toolName ->
            val definition = ToolDefinition.fromName(toolName)!!
            assertTrue(toolName in slippedKeysByTool || emptyParamTools.any { it.first == toolName }, "$toolName has no fixture")
            definition.argumentRepairs.aliases.forEach { alias ->
                assertTrue(
                    slippedKeysByTool[toolName].orEmpty().contains(alias.alias),
                    "$toolName alias ${alias.alias} has no slipped fixture",
                )
            }
        }
    }

    private companion object {
        val CODING_TOOL_NAMES =
            listOf(
                ToolDefinition.START_CODING_SESSION.name,
                ToolDefinition.RUN_COMMAND.name,
                ToolDefinition.READ_FILE.name,
                ToolDefinition.WRITE_FILE.name,
                ToolDefinition.EDIT_FILE.name,
                ToolDefinition.LIST_PROCESSES.name,
                ToolDefinition.READ_PROCESS_LOG.name,
                ToolDefinition.KILL_PROCESS.name,
                ToolDefinition.CODING_SESSION_STATUS.name,
                ToolDefinition.SET_CODING_TODOS.name,
                ToolDefinition.STOP_CODING_SESSION.name,
            )
    }
}
