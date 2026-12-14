package com.browntowndev.enclave.domain.util

import com.browntowndev.enclave.domain.util.AppendBlocksToolResultParser.AppendBlocksParseOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppendBlocksToolResultParserTest {
    @Test
    fun `artifactIdFromResultJson extracts top-level artifactId`() {
        assertEquals(
            "artifact-42",
            AppendBlocksToolResultParser.artifactIdFromResultJson("""{"artifactId":"artifact-42","status":"success"}"""),
        )
    }

    @Test
    fun `artifactIdFromResultJson returns null for missing blank or malformed payloads`() {
        assertEquals(null, AppendBlocksToolResultParser.artifactIdFromResultJson(null))
        assertEquals(null, AppendBlocksToolResultParser.artifactIdFromResultJson("""{"status":"success"}"""))
        assertEquals(null, AppendBlocksToolResultParser.artifactIdFromResultJson("""{"artifactId":"  "}"""))
        assertEquals("7", AppendBlocksToolResultParser.artifactIdFromResultJson("""{"artifactId":7}"""))
        assertEquals(null, AppendBlocksToolResultParser.artifactIdFromResultJson("not json"))
        assertEquals(null, AppendBlocksToolResultParser.artifactIdFromResultJson("""["artifact-42"]"""))
    }

    @Test
    fun `parseCompleteArtifact accepts nested fullDocument object`() {
        val raw =
            """
            {"status":"success","isComplete":true,"title":"My Doc","message":"done","totalBlocks":2,
            "fullDocument":{"version":"1.0","metadata":{"title":"My Doc"},"blocks":[{"type":"paragraph","text":"hi"}]}}
            """.trimIndent()

        val outcome = AppendBlocksToolResultParser.parseCompleteArtifact(raw)
        val parsed = outcome as AppendBlocksParseOutcome.Parsed
        assertEquals("My Doc", parsed.artifact.title)
        assertTrue(parsed.artifact.documentJson.contains("\"blocks\""))
        assertTrue(parsed.artifact.documentJson.contains("hi"))
    }

    @Test
    fun `parseCompleteArtifact accepts fullDocument as JSON string alternate wire shape`() {
        val innerDoc = """{"version":"1.0","metadata":{},"blocks":[]}"""
        val raw =
            """
            {"status":"success","isComplete":true,"title":"FromStringField","message":"done","totalBlocks":0,
            "fullDocument":${Json.encodeToString(JsonPrimitive(innerDoc))}}
            """.trimIndent()

        val outcome = AppendBlocksToolResultParser.parseCompleteArtifact(raw)
        val parsed = outcome as AppendBlocksParseOutcome.Parsed
        assertEquals("FromStringField", parsed.artifact.title)
        assertTrue(parsed.artifact.documentJson.contains("\"blocks\""))
    }

    @Test
    fun `parseCompleteArtifact unwraps double encoded root string`() {
        val inner =
            """
            {"status":"success","isComplete":true,"title":"Wrapped","message":"done","totalBlocks":0,
            "fullDocument":{"version":"1.0","metadata":{},"blocks":[]}}
            """.trimIndent()
        val wrapped = Json.encodeToString(JsonPrimitive(inner))

        val outcome = AppendBlocksToolResultParser.parseCompleteArtifact(wrapped)
        val parsed = outcome as AppendBlocksParseOutcome.Parsed
        assertEquals("Wrapped", parsed.artifact.title)
    }

    @Test
    fun `parseCompleteArtifact returns NotThisFormat when not complete`() {
        val raw =
            """
            {"status":"success","isComplete":false,"title":"X","message":"go on","totalBlocks":1}
            """.trimIndent()
        assertEquals(
            AppendBlocksParseOutcome.NotThisFormat,
            AppendBlocksToolResultParser.parseCompleteArtifact(raw),
        )
    }

    @Test
    fun `parseCompleteArtifact returns NotThisFormat on error status`() {
        val raw = """{"status":"error","message":"Artifact not found"}"""
        assertEquals(
            AppendBlocksParseOutcome.NotThisFormat,
            AppendBlocksToolResultParser.parseCompleteArtifact(raw),
        )
    }

    @Test
    fun `parseCompleteArtifact returns NotThisFormat for unrelated JSON shape`() {
        assertEquals(
            AppendBlocksParseOutcome.NotThisFormat,
            AppendBlocksToolResultParser.parseCompleteArtifact("""{"foo":1}"""),
        )
    }

    @Test
    fun `parseCompleteArtifact returns NotThisFormat for blank payload`() {
        assertEquals(
            AppendBlocksParseOutcome.NotThisFormat,
            AppendBlocksToolResultParser.parseCompleteArtifact(""),
        )
    }

    @Test
    fun `parseCompleteArtifact returns Malformed when complete payload misses fullDocument`() {
        val raw =
            """
            {"status":"success","isComplete":true,"title":"X","message":"done","totalBlocks":1}
            """.trimIndent()
        val outcome = AppendBlocksToolResultParser.parseCompleteArtifact(raw)
        val malformed = outcome as AppendBlocksParseOutcome.Malformed
        assertEquals("complete payload missing fullDocument", malformed.reason)
    }

    @Test
    fun `parseCompleteArtifact returns Malformed when fullDocument is corrupt`() {
        val raw =
            """
            {"status":"success","isComplete":true,"title":"X","message":"done","totalBlocks":1,
            "fullDocument":"{not valid json"}
            """.trimIndent()
        val outcome = AppendBlocksToolResultParser.parseCompleteArtifact(raw)
        val malformed = outcome as AppendBlocksParseOutcome.Malformed
        assertEquals("fullDocument is not a JSON object", malformed.reason)
    }

    @Test
    fun `parseCompleteArtifact returns Malformed for invalid JSON`() {
        val outcome = AppendBlocksToolResultParser.parseCompleteArtifact("{not json")
        val malformed = outcome as AppendBlocksParseOutcome.Malformed
        assertEquals("invalid JSON payload", malformed.reason)
    }
}
