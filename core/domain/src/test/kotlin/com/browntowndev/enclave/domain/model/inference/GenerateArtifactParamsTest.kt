package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.artifact.MimeType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GenerateArtifactParamsTest {
    @Test
    fun `default values`() {
        val params = GenerateArtifactParams(title = "Title", content = "Content")
        assertEquals(MimeType.PDF, params.targetFormat)
        assertEquals("Title", params.title)
        assertEquals("Content", params.content)
    }

    @Test
    fun `toRequest maps title and content and leaves targetFormat unset for user preference`() {
        val params =
            GenerateArtifactParams(
                targetFormat = MimeType.PDF,
                title = "Title",
                content = "Content",
            )
        val request = params.toRequest()
        assertNull(request.targetFormat)
        assertEquals("legacy_${params.title.hashCode()}", request.artifactId)
        assertEquals("Title", request.title)
        assertEquals("Content", request.content)
    }

    @Test
    fun `toRequest ignores model Word hint for persisted user preference`() {
        val params =
            GenerateArtifactParams(
                targetFormat = MimeType.WORD,
                title = "Report",
                content = "Content",
            )
        val request = params.toRequest()
        assertNull(request.targetFormat)
        assertEquals("legacy_${params.title.hashCode()}", request.artifactId)
        assertEquals("Report", request.title)
        assertEquals("Content", request.content)
    }

    // Regression: emitToolSideEffects reads "artifactId" (camelCase) from
    // append_blocks argumentsJson. The schema (and therefore the wire keys
    // the infrastructure codec produces) must stay camelCase (ENC-686:
    // AppendBlocksParams is plain Kotlin; its JSON keys are owned by the
    // infrastructure DTOs, which mirror these property names).
    @Test
    fun cl_tr_08_append_blocks_params_serializes_camel_case_keys() {
        val schema = ToolDefinition.APPEND_BLOCKS.schema
        assertTrue(schema.properties.containsKey("artifactId"), "CL-TR-08 artifactId")
        assertFalse(schema.properties.containsKey("artifact_id"), "CL-TR-08 no artifact_id key")
        assertTrue(schema.properties.containsKey("isComplete"))
        assertFalse(schema.properties.containsKey("is_complete"))
    }

    @Test
    fun `AppendBlocksParams serializes artifactId as camelCase key not snake_case`() {
        val schema = ToolDefinition.APPEND_BLOCKS.schema
        assertTrue(schema.properties.containsKey("artifactId"), "artifactId must be camelCase so emitToolSideEffects can read it")
        assertFalse(schema.properties.containsKey("artifact_id"), "snake_case key must not exist")
    }

    @Test
    fun `GenerateArtifactParams schema property names are unchanged without SerialName`() {
        // ENC-686 removed @Serializable/@SerialName from GenerateArtifactParams;
        // the former @SerialName("content") spelled the property name itself,
        // so generated schema keys must be byte-identical.
        val schema = ToolSchemaGenerator.generateSchema(GenerateArtifactParams::class)
        assertEquals(setOf("targetFormat", "title", "content"), schema.properties.keys)
        assertTrue(schema.properties.containsKey("content"))
    }
}
