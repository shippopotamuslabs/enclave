package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Family-atomic bundling battery (ENC-1318): expanding any single member of
 * any built-in atomic family produces the complete family plus transitive
 * prerequisites — never a partial family slice.
 */
class ToolBundleBatteryTest {
    @Test
    fun `every atomic family expands completely from every single member`() {
        ToolDefinition.ATOMIC_FAMILY_BUNDLES.forEach { family ->
            assertTrue(family.isNotEmpty(), "atomic family must be non-empty")
            family.forEach { seed ->
                val expanded = ToolDefinition.expandFamiliesAndPrerequisites(listOf(seed))
                assertEquals(
                    seed,
                    expanded.first(),
                    "seed tool '$seed' must stay first after expansion",
                )
                assertTrue(
                    expanded.containsAll(family),
                    "expanding '$seed' missed siblings: expected $family, got $expanded",
                )
                val prereqs = ToolDefinition.prerequisiteClosure(family).toSet()
                assertTrue(
                    expanded.containsAll(prereqs),
                    "expanding '$seed' missed prerequisites: expected $prereqs, got $expanded",
                )
                assertEquals(expanded.size, expanded.toSet().size, "expansion for '$seed' must be deduped")
                assertEquals(
                    expanded,
                    ToolDefinition.expandFamiliesAndPrerequisites(expanded),
                    "expansion for '$seed' must be idempotent",
                )
            }
        }
    }

    @Test
    fun `coding family always bundles list_coding_environments and run_command with start_coding_session`() {
        val expanded = ToolDefinition.expandFamiliesAndPrerequisites(listOf(ToolDefinition.START_CODING_SESSION.name))
        assertEquals(13, ToolDefinition.CODING_TOOL_NAME_SET.size)
        assertEquals(ToolDefinition.CODING_TOOL_NAME_SET, expanded.toSet())
        assertTrue(ToolDefinition.LIST_CODING_ENVIRONMENTS.name in expanded)
        assertTrue(ToolDefinition.LIST_SESSION_CHECKPOINTS.name in expanded)
        assertTrue(ToolDefinition.RUN_COMMAND.name in expanded)
    }

    @Test
    fun `unknown extension tools pass through unchanged without touching built-in families`() {
        val ext = listOf("mcp_github_list_prs", "mcp_slack_post")
        assertEquals(ext, ToolDefinition.expandFamiliesAndPrerequisites(ext))
    }
}
