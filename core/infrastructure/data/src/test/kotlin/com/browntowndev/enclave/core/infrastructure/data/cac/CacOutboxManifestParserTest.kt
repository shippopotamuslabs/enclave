package com.browntowndev.enclave.core.infrastructure.data.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CacOutboxManifestParserTest {
    @Test
    fun parse_validManifestReturnsItems() {
        val parsed =
            CacOutboxManifestParser.parse(
                """
                {"version":1,"items":[
                  {"filename":"report.pdf"},
                  {"filename":"page.html","replaces_item_id":"item-1","schema_version":2,
                   "schema_hash":"abc","migrations":{"renames":{"old":"new"},"drops":["legacy"],"defaults":{"theme":"tonal"}}}
                ]}
                """.trimIndent(),
            )

        assertNotNull(parsed)
        assertEquals(2, parsed?.items?.size)
        val page = parsed?.itemFor("page.html")
        assertEquals("item-1", page?.replacesItemId)
        assertEquals(2, page?.schemaVersion)
        assertEquals("abc", page?.schemaHash)
        assertEquals(mapOf("old" to "new"), page?.migrations?.renames)
        assertEquals(listOf("legacy"), page?.migrations?.drops)
        assertEquals("\"tonal\"", page?.migrations?.defaults?.get("theme"))
    }

    @Test
    fun parse_rejectsTenantAndUnknownKeys() {
        assertNull(CacOutboxManifestParser.parse("""{"version":1,"tenant":"t1","items":[]}"""))
        assertNull(CacOutboxManifestParser.parse("""{"version":1,"items":[{"filename":"a.pdf","tenant_id":"t1"}]}"""))
        assertNull(CacOutboxManifestParser.parse("""{"version":1,"items":[{"filename":"a.pdf","surprise":true}]}"""))
        assertNull(
            CacOutboxManifestParser.parse(
                """{"version":1,"items":[{"filename":"a.pdf","migrations":{"bogus":{}}}]}""",
            ),
        )
    }

    @Test
    fun parse_rejectsVersionAndMalformed() {
        assertNull(CacOutboxManifestParser.parse("""{"version":2,"items":[]}"""))
        assertNull(CacOutboxManifestParser.parse("""{"version":"1","items":[]}"""))
        assertNull(CacOutboxManifestParser.parse("""{"items":[]}"""))
        assertNull(CacOutboxManifestParser.parse("not json"))
        assertNull(CacOutboxManifestParser.parse("""{"version":1}"""))
    }

    @Test
    fun parse_rejectsDuplicatesAndBlankIdentity() {
        assertNull(
            CacOutboxManifestParser.parse(
                """{"version":1,"items":[{"filename":"a.pdf"},{"filename":"a.pdf"}]}""",
            ),
        )
        assertNull(
            CacOutboxManifestParser.parse(
                """{"version":1,"items":[{"filename":"a.pdf","replaces_item_id":"x"},{"filename":"b.pdf","replaces_item_id":"x"}]}""",
            ),
        )
        assertNull(
            CacOutboxManifestParser.parse(
                """{"version":1,"items":[{"filename":"a.pdf","replaces_item_id":"  "}]}""",
            ),
        )
        assertNull(
            CacOutboxManifestParser.parse(
                """{"version":1,"items":[{"filename":"a.pdf","schema_version":-1}]}""",
            ),
        )
        assertNull(
            CacOutboxManifestParser.parse(
                """{"version":1,"items":[{"filename":"a.pdf","schema_version":"2"}]}""",
            ),
        )
    }

    @Test
    fun parse_rejectsUnsafeRenames() {
        fun manifest(migrations: String) = """{"version":1,"items":[{"filename":"a.html","migrations":$migrations}]}"""
        assertNull(CacOutboxManifestParser.parse(manifest("""{"renames":{"a":"a"}}""")))
        assertNull(CacOutboxManifestParser.parse(manifest("""{"renames":{"a":"c","b":"c"}}""")))
        assertNull(CacOutboxManifestParser.parse(manifest("""{"renames":{"a":"b","b":"c"}}""")))
        assertNull(CacOutboxManifestParser.parse(manifest("""{"renames":{"a":"b"},"drops":["a"]}""")))
        assertNull(CacOutboxManifestParser.parse(manifest("""{"renames":{"__proto__":"x"}}""")))
        assertNull(CacOutboxManifestParser.parse(manifest("""{"drops":["__proto__"]}""")))
        assertNull(CacOutboxManifestParser.parse(manifest("""{"defaults":{"__proto__":1}}""")))
    }
    @Test
    fun `living document contract example parses with the real parser`() {
        val contract =
            com.browntowndev.enclave.domain.model.cac.LivingDocumentContract.CONTRACT_TEXT
        val exampleStart = contract.indexOf("{\"version\":1,\"items\":[{")
        assert(exampleStart >= 0) { "contract manifest example missing" }
        val exampleEnd = contract.indexOf("}]}\n", exampleStart)
        assert(exampleEnd > exampleStart) { "contract manifest example unterminated" }
        val example = contract.substring(exampleStart, exampleEnd + 3)

        val parsed = CacOutboxManifestParser.parse(example)

        assertNotNull(parsed)
        assertEquals("<new file>", parsed?.items?.single()?.filename)
        assertEquals("<existing LibraryItem id>", parsed?.items?.single()?.replacesItemId)
    }

}
