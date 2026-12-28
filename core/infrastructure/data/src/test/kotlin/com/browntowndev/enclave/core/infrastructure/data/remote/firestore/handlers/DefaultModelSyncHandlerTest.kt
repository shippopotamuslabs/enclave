@file:Suppress("ForbiddenMockKInTests")
// MockK is used only for com.google.firebase.firestore.DocumentSnapshot, a Firebase SDK class with no public constructor (ENC-28).

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeDefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DefaultModelSyncHandlerTest {
    private val handler = DefaultModelSyncHandler(testSyncContext())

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
    fun `valid MAIN and PROVIDED documents decode`() {
        val legacy =
            handler.fromFirestore(
                doc("MAIN", mapOf("local_config_id" to "local-1", "updated_at" to 7L)),
            )
        assertNotNull(legacy)
        assertEquals("local-1", legacy?.localConfigId?.value)

        val provided =
            handler.fromFirestore(
                doc(
                    "MAIN",
                    mapOf("source" to "PROVIDED", "provided_model_id" to "catalog-1"),
                ),
            )
        assertNotNull(provided)
        assertEquals(ModelSource.PROVIDED, provided?.source)
        assertEquals("catalog-1", provided?.providedModelId)
        assertEquals(ModelType.MAIN, provided?.modelType)
    }

    @Test
    fun `malformed document among valid ones is skipped without throwing`() {
        withRecordingDebugLog { logging ->
            // Unknown source maps to null, but the doc still carries provided_model_id:
            // constructing the entity would violate its invariant and kill every sync.
            val malformed =
                handler.fromFirestore(
                    doc(
                        "MAIN",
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
            assertTrue(logging.warningCalls.isEmpty())
        }
    }

    @Test
    fun `invariant-violating shapes are all skipped`() {
        withRecordingDebugLog { logging ->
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
            invalidDocs.forEach { snapshot ->
                assertNull(handler.fromFirestore(snapshot))
                assertTrue(!handler.isExpectedSkip(snapshot))
            }
            assertTrue(logging.warningCalls.isEmpty())
        }
    }


    @Test
    fun `unknown future document id is tolerated on read and delete`() =
        runTest {
            withRecordingDebugLog { logging ->
                val snapshot =
                    doc(
                        "FUTURE_SLOT",
                        mapOf("api_config_id" to "api-1", "updated_at" to 7L),
                    )

                assertNull(handler.fromFirestore(snapshot))
                assertTrue(handler.isExpectedSkip(snapshot))
                assertTrue(!handler.isExpectedSkip(doc("DEFAULT", mapOf("api_config_id" to "api-1", "updated_at" to 7L))))
                assertTrue(handler.isExpectedSkip(doc("FUTURE_SLOT_NEW_FK", mapOf("future_fk" to "x", "updated_at" to 7L))))
                handler.deleteLocal("FUTURE_SLOT")
                assertTrue(logging.warningCalls.any { it.second.contains("FUTURE_SLOT") })
            }
        }
    @Test
    fun `renamed DEFAULT row writes the DEFAULT document id`() =
        runTest {
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.DEFAULT,
                    source = ModelSource.PROVIDED,
                    providedModelId = "catalog-fast",
                    updatedAt = 42L,
                )

            assertEquals("DEFAULT", handler.getEntityId(entity))
            val written = handler.toFirestore(entity)
            assertEquals("catalog-fast", written["provided_model_id"])
            assertEquals(42L, written["updated_at"])
        }

    @Test
    fun `live DEFAULT document upserts the DEFAULT row without pending sync`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                    ),
                )
            val snapshot =
                doc(
                    "DEFAULT",
                    mapOf(
                        "source" to "PROVIDED",
                        "provided_model_id" to "catalog-default",
                        "updated_at" to 7L,
                    ),
                )
            val entity = localHandler.fromFirestore(snapshot)
            assertNotNull(entity)
            assertEquals(ModelType.DEFAULT, entity?.modelType)

            localHandler.upsertLocal(entity!!, snapshot, overwrite = false)

            val row = dao.defaultsByModelType[ModelType.DEFAULT]
            assertEquals("catalog-default", row?.providedModelId)
            assertEquals(0, row?.pendingSync)
            assertEquals(false, row?.deleted)
        }

    @Test
    fun `deleted DEFAULT document soft-deletes the DEFAULT row only`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            dao.upsert(
                DefaultModelEntity(
                    modelType = ModelType.DEFAULT,
                    source = ModelSource.PROVIDED,
                    providedModelId = "catalog-default",
                    updatedAt = 42L,
                ),
            )
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                    ),
                )

            localHandler.deleteLocal("DEFAULT")

            val row = dao.defaultsByModelType[ModelType.DEFAULT]
            assertEquals(true, row?.deleted)
            assertEquals(1, row?.pendingSync)
        }
}
