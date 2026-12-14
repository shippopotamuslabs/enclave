package com.browntowndev.enclave.domain.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArtifactBlockUtilTest {
    private fun block(json: String) = Json.parseToJsonElement(json)

    @Test
    fun `getVisibleText returns paragraph text`() {
        assertEquals("Hello", ArtifactBlockUtil.getVisibleText(block("""{"type":"paragraph","text":"Hello"}""")))
    }

    @Test
    fun `getVisibleText skips malformed list items only`() {
        val json = """{"type":"list","items":["one", {"bad":"object"}, "two", 42]}"""
        assertEquals("one\ntwo\n42", ArtifactBlockUtil.getVisibleText(block(json)))
    }

    @Test
    fun `getVisibleText skips malformed table cells and rows only`() {
        val json =
            """
            {"type":"table",
             "header":["Name", {"bad":"cell"}, "Age"],
             "rows":[["Ada", 36], "not-a-row", ["Grace", {"bad":"cell"}, 85]]}
            """.trimIndent()
        assertEquals("Name | Age\nAda | 36\nGrace | 85", ArtifactBlockUtil.getVisibleText(block(json)))
    }

    @Test
    fun `getVisibleText returns empty for non-object block`() {
        assertEquals("", ArtifactBlockUtil.getVisibleText(block("""["just","an","array"]""")))
    }

    @Test
    fun `getVisibleText returns empty for unknown block type`() {
        assertEquals("", ArtifactBlockUtil.getVisibleText(block("""{"type":"mystery","text":"hidden"}""")))
    }

    @Test
    fun `getVisibleText returns visible text for every element in a mixed document`() {
        val blocks =
            Json.parseToJsonElement(
                """[{"type":"heading","text":"Title"},{"type":"list","items":["a",{"x":1}]},{"type":"math","latex":"e=mc^2"}]""",
            ).jsonArray
        assertEquals(listOf("Title", "a", "e=mc^2"), blocks.map { ArtifactBlockUtil.getVisibleText(it) })
    }
}
