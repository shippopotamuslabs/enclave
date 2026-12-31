package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.IOException

class ShareSnapshotParserTest {
    @Test
    fun `parseSnapshotBody parses a well-formed body`() {
        val found =
            parseSnapshotBody(
                """{"payloadJson":"{\"id\":\"share-1\"}","media":[{"id":"m1","mime":"image/png","bytesB64":"AQID"}],"createdAt":111,"expiresAt":222}""",
            )

        assertEquals("""{"id":"share-1"}""", found.payloadJson)
        assertEquals(1, found.media.size)
        assertEquals("m1", found.media.single().id)
        assertEquals("image/png", found.media.single().mime)
        assertEquals("AQID", found.media.single().bytesB64)
        assertEquals(111L, found.createdAt)
        assertEquals(222L, found.expiresAt)
    }

    @Test
    fun `parseSnapshotBody throws IOException when payloadJson is missing`() {
        assertThrows(IOException::class.java) {
            parseSnapshotBody("""{"media":[]}""")
        }
    }

    @Test
    fun `parseSnapshotBody throws IOException on a non-object media entry`() {
        assertThrows(IOException::class.java) {
            parseSnapshotBody("""{"payloadJson":"{}","media":[42]}""")
        }
    }

    @Test
    fun `parseSnapshotBody throws IOException on blank bytesB64`() {
        assertThrows(IOException::class.java) {
            parseSnapshotBody("""{"payloadJson":"{}","media":[{"id":"m1","mime":"image/png","bytesB64":""}]}""")
        }
    }

    @Test
    fun `parseSnapshotBody throws IOException on missing media id`() {
        assertThrows(IOException::class.java) {
            parseSnapshotBody("""{"payloadJson":"{}","media":[{"mime":"image/png","bytesB64":"AQID"}]}""")
        }
    }
}
