package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Registry-level invariants for [ToolDefinition.prerequisites] (ENC-1318).
 */
class ToolPrerequisiteGraphTest {
    @Test
    fun `every declared prerequisite names a real tool and never itself`() {
        val validNames = ToolDefinition.ALL_TOOLS.mapTo(mutableSetOf()) { it.name }
        ToolDefinition.ALL_TOOLS.forEach { tool ->
            tool.prerequisites.forEach { prereq ->
                assertTrue(
                    prereq in validNames,
                    "Tool '${tool.name}' declares unknown prerequisite '$prereq'",
                )
                assertFalse(
                    prereq == tool.name,
                    "Tool '${tool.name}' must not declare itself as a prerequisite",
                )
            }
        }
    }

    @Test
    fun `prerequisite graph is acyclic`() {
        val byName = ToolDefinition.ALL_TOOLS.associateBy { it.name }
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()

        fun dfs(name: String) {
            if (name in visited) return
            assertTrue(
                visiting.add(name),
                "Cycle detected in ToolDefinition.prerequisites involving '$name'",
            )
            byName[name]?.prerequisites?.forEach(::dfs)
            visiting.remove(name)
            visited.add(name)
        }

        ToolDefinition.ALL_TOOLS.forEach { dfs(it.name) }
    }

    @Test
    fun `coding session prerequisites close transitively to list_coding_environments`() {
        assertEquals(
            setOf(ToolDefinition.LIST_CODING_ENVIRONMENTS.name),
            ToolDefinition.START_CODING_SESSION.prerequisites,
        )
        assertTrue(
            ToolDefinition.LIST_CODING_ENVIRONMENTS.prerequisites.isEmpty(),
            "list_coding_environments must remain prerequisite-free",
        )
        assertTrue(
            ToolDefinition.CODING_SESSION_STATUS.prerequisites.isEmpty(),
            "coding_session_status works without a session and must remain prerequisite-free",
        )

        val startClosure = ToolDefinition.prerequisiteClosure(listOf(ToolDefinition.START_CODING_SESSION.name))
        assertEquals(
            listOf(
                ToolDefinition.START_CODING_SESSION.name,
                ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
            ),
            startClosure,
        )

        val runClosure = ToolDefinition.prerequisiteClosure(listOf(ToolDefinition.RUN_COMMAND.name))
        assertEquals(
            listOf(
                ToolDefinition.RUN_COMMAND.name,
                ToolDefinition.START_CODING_SESSION.name,
                ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
            ),
            runClosure,
        )
    }

    @Test
    fun `library prerequisites resolve cleanly and closure is idempotent`() {
        assertEquals(
            setOf(ToolDefinition.SEARCH_LIBRARY.name, ToolDefinition.LIST_LIBRARY_DOCUMENTS.name),
            ToolDefinition.ATTACH_LIBRARY_DOCUMENT.prerequisites,
        )

        val once = ToolDefinition.prerequisiteClosure(listOf(ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name))
        assertTrue(
            once.containsAll(listOf(ToolDefinition.SEARCH_LIBRARY.name, ToolDefinition.LIST_LIBRARY_DOCUMENTS.name)),
        )
        assertEquals(once, ToolDefinition.prerequisiteClosure(once))
        assertEquals(listOf("unknown_ext_tool"), ToolDefinition.prerequisiteClosure(listOf("unknown_ext_tool")))
    }

    @Test
    fun `coding tool definitions and params omit duplicate prose prerequisite hints and environment guesses`() {
        val startDesc = ToolDefinition.START_CODING_SESSION.description
        assertFalse(startDesc.contains("list_coding_environments first"))
        assertFalse(startDesc.contains("python-documents-data"))
        assertFalse(startDesc.contains("node-typescript"))

        val startSchema = ToolDefinition.START_CODING_SESSION.parametersJson
        assertFalse(startSchema.contains("list_coding_environments first"))

        assertFalse(ToolDefinition.RUN_COMMAND.description.contains("call start_coding_session first"))
        assertFalse(ToolDefinition.READ_FILE.description.contains("start_coding_session first"))
    }

    @Test
    fun `coding tool descriptions state outbox placement, text-only writes, and the two-part contract pointer`() {
        val startDesc = ToolDefinition.START_CODING_SESSION.description
        assertTrue(startDesc.contains("unpublished environment cannot be created from chat"))
        assertTrue(startDesc.contains("place finished deliverables in the session outbox"))
        assertTrue(startDesc.contains("for the deliverables rules"))
        assertTrue(startDesc.contains("living-HTML annex"))

        val runDesc = ToolDefinition.RUN_COMMAND.description
        assertTrue(runDesc.contains("Put finished deliverables in the session outbox"))
        assertTrue(runDesc.contains("scratch"))

        val writeDesc = ToolDefinition.WRITE_FILE.description
        assertTrue(writeDesc.contains("Text files only"))
        assertTrue(writeDesc.contains("python-docx"))
        assertTrue(writeDesc.contains("Put every file the user should keep in outbox/ in the session workspace"))

        assertTrue(ToolDefinition.WRITE_FILE.parametersJson.contains("Text only"))
    }

    @Test
    fun `coding tool descriptions state the new-project default-workspace path`() {
        assertTrue(
            ToolDefinition.START_CODING_SESSION.description.contains("never invent an environment name"),
        )
        assertTrue(
            ToolDefinition.START_CODING_SESSION.description.contains("default workspace"),
        )
        assertTrue(
            ToolDefinition.LIST_CODING_ENVIRONMENTS.description.contains(
                "omit environment and project to start in the default workspace",
            ),
        )
    }
}
