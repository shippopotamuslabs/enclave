package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-985 universe pins. `ALL_TOOLS` is derived by reflecting over the
 * [ToolDefinition] companion's declared ToolDefinition fields and filtering
 * on [ToolKind], so a tool cannot be declared and forgotten: it enters the
 * universe by construction. These tests pin the mechanism's observable
 * contract (exact order, exact membership, kind filtering) so a change in
 * declaration order or a miscategorised tool fails loudly instead of
 * silently reshaping the catalog. The reflection here is test-side only;
 * companion properties are stored as static fields on the outer class, so
 * the companion case reflects over ToolDefinition's static fields, while
 * the ProfileAnalysisTools object case reflects over its instance fields.
 */
class ToolUniverseTest {
    @Test
    fun `ALL_TOOLS names in exact universe order`() {
        assertEquals(
            listOf(
                "tool_discovery_tool",
                "read_context_reference",
                "web_search",
                "web_extract",
                "attached_image_inspect",
                "search_chat_history",
                "search_chat",
                "get_message_context",
                "manage_memories",
                "start_artifact",
                "append_blocks",
                "search_current_artifact",
                "search_x_recent",
                "generate_image",
                "generate_video",
                "generate_music",
                "x_get_thread",
                "x_trending",
                "x_user_tweets",
                "x_mention_search",
                "start_coding_session",
                "list_coding_environments",
                "run_command",
                "read_file",
                "write_file",
                "edit_file",
                "list_processes",
                "read_process_log",
                "kill_process",
                "coding_session_status",
                "set_coding_todos",
                "stop_coding_session",
                "search_library",
                "list_library_documents",
                "attach_library_document",
            ),
            ToolDefinition.ALL_TOOLS.map { it.name },
        )
    }

    @Test
    fun `CODING_TOOL_NAMES in exact family order`() {
        assertEquals(
            listOf(
                "start_coding_session",
                "list_coding_environments",
                "run_command",
                "read_file",
                "write_file",
                "edit_file",
                "list_processes",
                "read_process_log",
                "kill_process",
                "coding_session_status",
                "set_coding_todos",
                "stop_coding_session",
            ),
            ToolDefinition.CODING_TOOL_NAMES,
        )
        assertEquals(
            ToolDefinition.ALL_TOOLS.filter { ToolCategory.CODING in it.categories },
            ToolDefinition.CODING_TOOLS,
        )
    }

    @Test
    fun `every companion-declared ToolDefinition is in the universe or is a pseudo-tool`() {
        val declared = declaredCompanionTools()

        // REAL tools keep declaration order in ALL_TOOLS; pseudo-tools are
        // exactly the declared remainder, held in PSEUDO_TOOLS.
        assertEquals(declared.filter { it.kind == ToolKind.REAL }, ToolDefinition.ALL_TOOLS)
        assertEquals(declared.filter { it.kind == ToolKind.PSEUDO }, ToolDefinition.PSEUDO_TOOLS)
        assertEquals(declared.toSet(), (ToolDefinition.ALL_TOOLS + ToolDefinition.PSEUDO_TOOLS).toSet())
    }

    @Test
    fun `GENERATE_ARTIFACT is a declared pseudo-tool outside ALL_TOOLS but inside generation scope`() {
        val declared = declaredCompanionTools()

        assertTrue(ToolDefinition.GENERATE_ARTIFACT in declared, "GENERATE_ARTIFACT must be a companion-declared field")
        assertEquals(ToolKind.PSEUDO, ToolDefinition.GENERATE_ARTIFACT.kind)
        assertEquals(listOf(ToolDefinition.GENERATE_ARTIFACT), ToolDefinition.PSEUDO_TOOLS)
        assertFalse(ToolDefinition.GENERATE_ARTIFACT in ToolDefinition.ALL_TOOLS)
        assertTrue(ToolDefinition.GENERATE_ARTIFACT in ToolDefinition.ALL_GENERATED_TOOLS)
        assertNull(ToolDefinition.fromName("generate_artifact"))
        assertEquals(
            ToolDefinition.GENERATE_ARTIFACT,
            ToolDefinition.fromNameInGenerationScope("generate_artifact"),
        )
    }

    @Test
    fun `ALL_TOOLS has no duplicates and every entry declares a category`() {
        assertEquals(
            ToolDefinition.ALL_TOOLS.size,
            ToolDefinition.ALL_TOOLS.distinct().size,
            "ALL_TOOLS must not contain duplicate definitions",
        )
        assertEquals(
            ToolDefinition.ALL_TOOLS.size,
            ToolDefinition.ALL_TOOLS.map { it.name }.distinct().size,
            "ALL_TOOLS must not contain duplicate tool names",
        )
        ToolDefinition.ALL_TOOLS.forEach { tool ->
            assertTrue(tool.categories.isNotEmpty(), "${tool.name} declares no category and would fall out of every derived group")
            assertEquals(ToolKind.REAL, tool.kind, "${tool.name} is in ALL_TOOLS but is not REAL")
        }
    }

    @Test
    fun `every ProfileAnalysisTools-declared ToolDefinition is in ALL_PROFILE_TOOLS`() {
        // ProfileAnalysisTools has the same shape (individual vals plus a
        // hand-maintained list), so it gets the same completeness pin.
        val declared = declaredTools(ProfileAnalysisTools, ProfileAnalysisTools::class.java)

        assertEquals(declared.toSet(), ProfileAnalysisTools.ALL_PROFILE_TOOLS.toSet())
        assertEquals(
            ProfileAnalysisTools.ALL_PROFILE_TOOLS.size,
            ProfileAnalysisTools.ALL_PROFILE_TOOLS.distinct().size,
            "ALL_PROFILE_TOOLS must not contain duplicates",
        )
    }

    private fun declaredCompanionTools(): List<ToolDefinition> =
        ToolDefinition::class.java.declaredFields
            .filter { field ->
                field.type == ToolDefinition::class.java &&
                    java.lang.reflect.Modifier.isStatic(field.modifiers)
            }
            .map { field ->
                field.isAccessible = true
                field.get(null) as ToolDefinition
            }

    private fun declaredTools(
        target: Any,
        clazz: Class<*>,
    ): List<ToolDefinition> =
        clazz.declaredFields
            .filter { field -> field.type == ToolDefinition::class.java }
            .map { field ->
                field.isAccessible = true
                field.get(target) as ToolDefinition
            }
}
