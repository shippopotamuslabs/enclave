@file:Suppress("ForbiddenMockKInTests")
// MockK is used only for com.google.firebase.firestore.DocumentSnapshot, a Firebase SDK class with no public constructor (ENC-28).

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DefaultModelSyncHandlerTest {
    private val loggingPort = FakeLoggingPort()
    private val handler = DefaultModelSyncHandler(testSyncContext(loggingPort = loggingPort))

    private fun doc(
        id: String,
        fields: Map<String, Any?>,
    ): DocumentSnapshot {
        val snapshot = mockk<DocumentSnapshot>()
        every { snapshot.id } returns id
        every { snapshot.getString(any()) } answers { fields[firstArg<String>()] as? String }
        every { snapshot.getLong(any()) } answers { fields[firstArg<String>()] as? Long }
        every { snapshot.getBoolean(any()) } answers { fields[firstArg<String>()] as? Boolean }
        return snapshot
    }

    @Test
    fun `valid legacy and PROVIDED documents decode`() {
        val legacy =
            handler.fromFirestore(
                doc("MAIN", mapOf("local_config_id" to "local-1", "updated_at" to 7L)),
            )
        assertNotNull(legacy)
        assertEquals("local-1", legacy?.localConfigId?.value)

        val provided =
            handler.fromFirestore(
                doc(
                    "THINKING",
                    mapOf("source" to "PROVIDED", "provided_model_id" to "catalog-1"),
                ),
            )
        assertNotNull(provided)
        assertEquals(ModelSource.PROVIDED, provided?.source)
        assertEquals("catalog-1", provided?.providedModelId)
        assertEquals(ModelType.THINKING, provided?.modelType)
    }

    @Test
    fun `malformed document among valid ones is skipped without throwing`() {
        // Unknown source maps to null, but the doc still carries provided_model_id:
        // constructing the entity would violate its invariant and kill every sync.
        val malformed =
            handler.fromFirestore(
                doc(
                    "FAST",
                    mapOf(
                        "source" to "SOME_FUTURE_SOURCE",
                        "provided_model_id" to "catalog-orphan",
                        "local_config_id" to "local-1",
                    ),
                ),
            )
        assertNull(malformed)

        val valid =
            handler.fromFirestore(
                doc("MAIN", mapOf("api_config_id" to "api-1")),
            )
        assertNotNull(valid)
        assertEquals("api-1", valid?.apiConfigId?.value)
        assertTrue(loggingPort.warningCalls.any { it.second.contains("FAST") })
    }

    @Test
    fun `invariant-violating shapes are all skipped`() {
        val invalidDocs =
            listOf(
                // PROVIDED with blank catalog id.
                doc("MAIN", mapOf("source" to "PROVIDED", "provided_model_id" to " ")),
                // PROVIDED with a config FK.
                doc(
                    "MAIN",
                    mapOf(
                        "source" to "PROVIDED",
                        "provided_model_id" to "catalog-1",
                        "api_config_id" to "api-1",
                    ),
                ),
                // Non-PROVIDED with provided_model_id and no FK.
                doc("MAIN", mapOf("provided_model_id" to "catalog-1")),
                // Non-PROVIDED with zero FKs.
                doc("MAIN", emptyMap()),
                // Non-PROVIDED with two FKs.
                doc(
                    "MAIN",
                    mapOf("local_config_id" to "local-1", "api_config_id" to "api-1"),
                ),
            )
        invalidDocs.forEach { snapshot -> assertNull(handler.fromFirestore(snapshot)) }
        assertEquals(invalidDocs.size, loggingPort.warningCalls.size)
    }
}
