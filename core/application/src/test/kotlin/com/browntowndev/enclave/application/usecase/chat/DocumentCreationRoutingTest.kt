package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1092 availability switch: exactly one document path per turn.
 * CAC active → coding tools only. CAC inactive or local model → the
 * docgen artifact tools only.
 */
class DocumentCreationRoutingTest {
    private val artifactNames =
        setOf(
            ToolDefinition.START_ARTIFACT.name,
            ToolDefinition.APPEND_BLOCKS.name,
            ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
        )
    private val codingNames = ToolDefinition.CODING_TOOLS.map { it.name }.toSet()

    private fun names(
        cacConfigured: Boolean,
        isLocalModel: Boolean,
    ): Set<String> =
        eligibleTools(
            webSearchConfigured = false,
            xSearchConfigured = false,
            cacConfigured = cacConfigured,
            isLocalModel = isLocalModel,
            imageHandling = ChatImageHandling.NONE,
            mediaTools = MediaToolSelection(imageTool = null, videoTool = null, musicTool = null),
        ).map { it.name }.toSet()

    @Test
    fun `cac configured non-local gets coding path and no artifact tools`() {
        val toolNames = names(cacConfigured = true, isLocalModel = false)

        assertTrue(toolNames.containsAll(codingNames))
        assertFalse(toolNames.any { it in artifactNames })
    }

    @Test
    fun `cac configured local model gets artifact path and no coding tools`() {
        val toolNames = names(cacConfigured = true, isLocalModel = true)

        assertTrue(toolNames.containsAll(artifactNames))
        assertFalse(toolNames.any { it in codingNames })
    }

    @Test
    fun `cac unconfigured gets artifact path and no coding tools`() {
        val toolNames = names(cacConfigured = false, isLocalModel = false)

        assertTrue(toolNames.containsAll(artifactNames))
        assertFalse(toolNames.any { it in codingNames })
    }

    @Test
    fun `cac unconfigured local model gets artifact path only`() {
        val toolNames = names(cacConfigured = false, isLocalModel = true)

        assertTrue(toolNames.containsAll(artifactNames))
        assertFalse(toolNames.any { it in codingNames })
    }

    @Test
    fun `exactly one document path in every switch state`() {
        val states =
            listOf(
                true to false,
                true to true,
                false to false,
                false to true,
            )
        for ((cacConfigured, isLocalModel) in states) {
            val toolNames = names(cacConfigured, isLocalModel)
            val hasCoding = toolNames.any { it in codingNames }
            val hasArtifact = toolNames.any { it in artifactNames }
            assertTrue(hasCoding xor hasArtifact, "cac=$cacConfigured local=$isLocalModel")
        }
    }
}
