package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgentLoopToolDiscoverySemanticsTest {
    @Test
    fun `TSD-26 enclave default semantics reference search_tools discovery`() {
        val semantics = AgentLoopToolSemanticsConfig.enclaveDefault()

        assertEquals(ToolDefinition.SEARCH_TOOLS.name, semantics.discovery?.toolName)
        assertEquals("capability", semantics.discovery?.requestFieldName)
        val exemptions = semantics.discovery?.gateExemptions.orEmpty().associateBy { it.toolName }
        assertEquals(false, exemptions[ToolDefinition.SEARCH_TOOLS.name]?.activates)
        assertEquals(true, exemptions[ToolDefinition.READ_CONTEXT_REFERENCE.name]?.activates)
        assertTrue(exemptions.values.all { it.reason.isNotBlank() })
    }

    @Test
    fun `enclave default greedy extensions derive from tool definitions`() {
        val semantics = AgentLoopToolSemanticsConfig.enclaveDefault()

        val expected =
            ToolDefinition.ALL_TOOLS.mapNotNull { def ->
                def.greedyExtensionTurns?.let { turns -> def.name to turns.toUInt() }
            }
        assertEquals(expected, semantics.greedyExtensionTools.map { it.toolName to it.extraTurns })
    }
}
