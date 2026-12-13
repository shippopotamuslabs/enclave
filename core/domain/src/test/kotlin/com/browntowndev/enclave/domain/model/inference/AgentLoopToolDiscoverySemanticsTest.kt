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
    fun `enclave default artifact and compaction reference artifact tool constants`() {
        val semantics = AgentLoopToolSemanticsConfig.enclaveDefault()

        assertEquals(ToolDefinition.START_ARTIFACT.name, semantics.artifact?.startToolName)
        assertEquals(ToolDefinition.APPEND_BLOCKS.name, semantics.artifact?.appendToolName)
        assertEquals("artifactId", semantics.artifact?.idField)
        assertEquals("blocks", semantics.artifact?.appendBlocksField)
        assertEquals("isComplete", semantics.artifact?.completionField)
        assertEquals(ToolDefinition.APPEND_BLOCKS.name, semantics.compaction?.artifactSquash?.appendToolName)
        assertEquals(
            listOf(ToolDefinition.APPEND_BLOCKS.name to 20u),
            semantics.greedyExtensionTools.map { it.toolName to it.extraTurns },
        )
    }
}
