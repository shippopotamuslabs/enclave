package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CacOutboxManifestPolicyTest {
    @Test
    fun parse_validManifestReturnsItems() {
        val parsed =
            CacOutboxManifestPolicy.parse(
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
        assertEquals("tonal", page?.migrations?.defaults?.get("theme")?.toString()?.trim('"'))
    }

    @Test
    fun parse_rejectsTenantAndUnknownKeys() {
        assertNull(CacOutboxManifestPolicy.parse("""{"version":1,"tenant":"t1","items":[]}"""))
        assertNull(CacOutboxManifestPolicy.parse("""{"version":1,"items":[{"filename":"a.pdf","tenant_id":"t1"}]}"""))
        assertNull(CacOutboxManifestPolicy.parse("""{"version":1,"items":[{"filename":"a.pdf","surprise":true}]}"""))
        assertNull(
            CacOutboxManifestPolicy.parse(
                """{"version":1,"items":[{"filename":"a.pdf","migrations":{"bogus":{}}}]}""",
            ),
        )
    }

    @Test
    fun parse_rejectsVersionAndMalformed() {
        assertNull(CacOutboxManifestPolicy.parse("""{"version":2,"items":[]}"""))
        assertNull(CacOutboxManifestPolicy.parse("""{"items":[]}"""))
        assertNull(CacOutboxManifestPolicy.parse("not json"))
        assertNull(CacOutboxManifestPolicy.parse("""{"version":1}"""))
    }

    @Test
    fun parse_rejectsDuplicates() {
        assertNull(
            CacOutboxManifestPolicy.parse(
                """{"version":1,"items":[{"filename":"a.pdf"},{"filename":"a.pdf"}]}""",
            ),
        )
        assertNull(
            CacOutboxManifestPolicy.parse(
                """{"version":1,"items":[{"filename":"a.pdf","replaces_item_id":"x"},{"filename":"b.pdf","replaces_item_id":"x"}]}""",
            ),
        )
    }

    @Test
    fun parse_rejectsUnsafeRenames() {
        fun manifest(migrations: String) = """{"version":1,"items":[{"filename":"a.html","migrations":$migrations}]}"""
        // self-rename
        assertNull(CacOutboxManifestPolicy.parse(manifest("""{"renames":{"a":"a"}}""")))
        // duplicate target
        assertNull(CacOutboxManifestPolicy.parse(manifest("""{"renames":{"a":"c","b":"c"}}""")))
        // chain
        assertNull(CacOutboxManifestPolicy.parse(manifest("""{"renames":{"a":"b","b":"c"}}""")))
        // rename source also dropped
        assertNull(CacOutboxManifestPolicy.parse(manifest("""{"renames":{"a":"b"},"drops":["a"]}""")))
        // __proto__ as rename source / drop / default key
        assertNull(CacOutboxManifestPolicy.parse(manifest("""{"renames":{"__proto__":"x"}}""")))
        assertNull(CacOutboxManifestPolicy.parse(manifest("""{"drops":["__proto__"]}""")))
        assertNull(CacOutboxManifestPolicy.parse(manifest("""{"defaults":{"__proto__":1}}""")))
    }
}
