@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for FirebaseFirestore, which has no JVM fake (ENC-28 pattern).

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1387: pins [MapDocumentSnapshotFactory] against the resolved Firestore SDK.
 * If an SDK bump breaks the reflective `fromDocument` path, this fails loudly.
 */
@ExtendWith(RobolectricExtension::class)
class MapDocumentSnapshotFactoryTest {
    private val firestore = mockk<FirebaseFirestore>(relaxed = true)

    @Test
    fun create_roundTripsScalarMapAndListFields() {
        val snapshot =
            MapDocumentSnapshotFactory.create(
                firestore = firestore,
                path = "users/alice/messages/msg-1",
                data =
                    mapOf<String, Any?>(
                        "content" to "PCENC:v1:aes-gcm:hello",
                        "created_at" to 42L,
                        "count" to 7,
                        "pinned" to true,
                        "score" to 1.5,
                        "nothing" to null,
                        "nested" to mapOf("inner" to "value"),
                        "tags" to listOf("a", "b"),
                        "raw" to Blob.fromBytes(byteArrayOf(1, 2, 3)),
                    ),
            )

        assertTrue(snapshot.exists())
        assertEquals("msg-1", snapshot.id)
        assertEquals("messages", snapshot.reference.parent.id)
        assertEquals("PCENC:v1:aes-gcm:hello", snapshot.getString("content"))
        assertEquals(42L, snapshot.getLong("created_at"))
        assertEquals(7L, snapshot.getLong("count"))
        assertEquals(true, snapshot.getBoolean("pinned"))
        assertEquals(1.5, snapshot.getDouble("score"))
        assertEquals(null, snapshot.getString("nothing"))
        assertEquals("value", (snapshot.get("nested") as Map<*, *>)["inner"])
        assertEquals(listOf("a", "b"), snapshot.get("tags"))
        assertEquals(listOf(1.toByte(), 2.toByte(), 3.toByte()), snapshot.getBlob("raw")?.toBytes()?.toList())
        assertFalse(snapshot.contains("missing"))
    }
}
