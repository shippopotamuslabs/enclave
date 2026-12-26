@file:Suppress("ForbiddenMockKInTests")
// MockK is used only for com.google.firebase.firestore.DocumentSnapshot, a Firebase SDK class with no public constructor (ENC-28).

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.settings.CaptureLegacyThinkingTargetUseCase
import com.browntowndev.enclave.application.usecase.settings.SetByokModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.SetLocalModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.core.infrastructure.data.FakeDefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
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
        assertTrue(loggingPort.warningCalls.isEmpty())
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
        invalidDocs.forEach { snapshot ->
            assertNull(handler.fromFirestore(snapshot))
            assertTrue(!handler.isExpectedSkip(snapshot))
        }
        assertTrue(loggingPort.warningCalls.isEmpty())
    }

    private fun captureUseCase(
        providedPort: FakeEnabledModelsPort,
        defaultPort: FakeDefaultModelPort = FakeDefaultModelPort(),
    ): CaptureLegacyThinkingTargetUseCase =
        CaptureLegacyThinkingTargetUseCase(
            setModelEnabled = SetModelEnabledUseCase(EnabledModelsGuard(providedPort), defaultPort),
            setByokModelEnabled =
                SetByokModelEnabledUseCase(
                    ByokEnabledModelsGuard(FakeByokEnabledModelsPort()),
                    defaultPort,
                    FakeApiModelPort(),
                ),
            setLocalModelEnabled =
                SetLocalModelEnabledUseCase(
                    LocalEnabledModelsGuard(FakeLocalEnabledModelsPort()),
                    defaultPort,
                    FakeLocalModelPort(),
                ),
            apiModelPort = FakeApiModelPort(),
        )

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
    fun `legacy FAST document maps to DEFAULT assignment with pending sync and FAST tombstone`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                    ),
                )
            val snapshot =
                doc(
                    "FAST",
                    mapOf(
                        "source" to "PROVIDED",
                        "provided_model_id" to "catalog-fast",
                        "updated_at" to 7L,
                    ),
                )
            val entity = localHandler.fromFirestore(snapshot)
            assertNotNull(entity)
            assertEquals(ModelType.DEFAULT, entity?.modelType)

            localHandler.upsertLocal(entity!!, snapshot, overwrite = false)

            val defaultRow = dao.defaultsByModelType[ModelType.DEFAULT]
            assertEquals("catalog-fast", defaultRow?.providedModelId)
            assertEquals(1, defaultRow?.pendingSync)
            assertEquals(false, defaultRow?.deleted)
            @Suppress("DEPRECATION")
            val fastTombstone = dao.defaultsByModelType[ModelType.FAST]
            assertEquals(true, fastTombstone?.deleted)
            assertEquals(1, fastTombstone?.pendingSync)
        }

    @Test
    fun `legacy THINKING document is captured and leaves no THINKING assignment row`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            val providedPort = FakeEnabledModelsPort()
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                        legacyThinkingCapture = captureUseCase(providedPort),
                    ),
                )
            val snapshot =
                doc(
                    "THINKING",
                    mapOf(
                        "source" to "PROVIDED",
                        "provided_model_id" to "catalog-thinking",
                        "updated_at" to 7L,
                    ),
                )
            val entity = localHandler.fromFirestore(snapshot)
            assertNotNull(entity)

            localHandler.upsertLocal(entity!!, snapshot, overwrite = false)

            assertEquals(setOf("catalog-thinking"), providedPort.getState().enabledModelIds)
            assertNull(dao.getDefault(ModelType.THINKING))
            val tombstone = dao.defaultsByModelType[ModelType.THINKING]
            assertEquals(true, tombstone?.deleted)
            assertEquals(1, tombstone?.pendingSync)
        }

    @Test
    fun `unknown future document id is tolerated on read and delete`() =
        runTest {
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
            assertTrue(loggingPort.warningCalls.any { it.second.contains("FUTURE_SLOT") })
        }

    @Test
    fun `legacy FAST api document decodes to DEFAULT with api config`() {
        val snapshot =
            doc(
                "FAST",
                mapOf("api_config_id" to "api-1", "updated_at" to 7L),
            )
        val entity = handler.fromFirestore(snapshot)

        assertNotNull(entity)
        assertEquals(ModelType.DEFAULT, entity?.modelType)
        assertEquals(ApiModelConfigurationId("api-1"), entity?.apiConfigId)
    }

    private suspend fun seedDefaultRow(
        dao: FakeDefaultModelsDao,
        updatedAt: Long,
    ) {
        dao.upsert(
            DefaultModelEntity(
                modelType = ModelType.DEFAULT,
                source = ModelSource.PROVIDED,
                providedModelId = "catalog-default",
                updatedAt = updatedAt,
            ),
        )
    }

    private fun deletedFastSnapshot(updatedAt: Long = 7L): DocumentSnapshot =
        doc(
            "FAST",
            mapOf(
                "source" to "PROVIDED",
                "provided_model_id" to "catalog-fast",
                "updated_at" to updatedAt,
                "deleted" to true,
            ),
        )

    @Test
    fun `deleted legacy FAST document leaves newer DEFAULT assignment intact`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            seedDefaultRow(dao, updatedAt = 100L)
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                    ),
                )
            val snapshot = deletedFastSnapshot()
            val entity = localHandler.fromFirestore(snapshot)
            assertNotNull(entity)
            @Suppress("DEPRECATION")
            assertEquals(ModelType.FAST, entity?.modelType)

            localHandler.upsertLocal(entity!!, snapshot, overwrite = false)

            val defaultRow = dao.defaultsByModelType[ModelType.DEFAULT]
            assertEquals(false, defaultRow?.deleted)
            assertEquals("catalog-default", defaultRow?.providedModelId)
            @Suppress("DEPRECATION")
            val fastRow = dao.defaultsByModelType[ModelType.FAST]
            assertEquals(true, fastRow?.deleted)
        }

    @Test
    fun `deleted legacy FAST document leaves older DEFAULT assignment intact`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            seedDefaultRow(dao, updatedAt = 1L)
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                    ),
                )
            val snapshot = deletedFastSnapshot()
            val entity = localHandler.fromFirestore(snapshot)
            assertNotNull(entity)

            localHandler.upsertLocal(entity!!, snapshot, overwrite = false)

            val defaultRow = dao.defaultsByModelType[ModelType.DEFAULT]
            assertEquals(false, defaultRow?.deleted)
            assertEquals("catalog-default", defaultRow?.providedModelId)
            @Suppress("DEPRECATION")
            val fastRow = dao.defaultsByModelType[ModelType.FAST]
            assertEquals(true, fastRow?.deleted)
        }

    @Test
    fun `second deleted FAST pull after tombstone push still leaves DEFAULT intact`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            seedDefaultRow(dao, updatedAt = 1L)
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                    ),
                )
            val snapshot = deletedFastSnapshot()
            val first = localHandler.fromFirestore(snapshot)
            assertNotNull(first)
            localHandler.upsertLocal(first!!, snapshot, overwrite = false)

            // Simulate the tombstone push: claim pending rows, then mark
            // the FAST tombstone synced.
            dao.claimPending()
            @Suppress("DEPRECATION")
            dao.markSynced(listOf(ModelType.FAST))

            val second = localHandler.fromFirestore(snapshot)
            assertNotNull(second)
            localHandler.upsertLocal(second!!, snapshot, overwrite = false)

            val defaultRow = dao.defaultsByModelType[ModelType.DEFAULT]
            assertEquals(false, defaultRow?.deleted)
            assertEquals("catalog-default", defaultRow?.providedModelId)
            @Suppress("DEPRECATION")
            val fastRow = dao.defaultsByModelType[ModelType.FAST]
            assertEquals(true, fastRow?.deleted)
        }

    @Test
    fun `deleteLocal FAST soft-deletes FAST row only`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            seedDefaultRow(dao, updatedAt = 42L)
            @Suppress("DEPRECATION")
            dao.upsert(
                DefaultModelEntity(
                    modelType = ModelType.FAST,
                    source = ModelSource.PROVIDED,
                    providedModelId = "catalog-fast",
                    updatedAt = 42L,
                ),
            )
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                    ),
                )

            localHandler.deleteLocal("FAST")

            @Suppress("DEPRECATION")
            val fastRow = dao.defaultsByModelType[ModelType.FAST]
            assertEquals(true, fastRow?.deleted)
            assertEquals(1, fastRow?.pendingSync)
            val defaultRow = dao.defaultsByModelType[ModelType.DEFAULT]
            assertEquals(false, defaultRow?.deleted)
            assertEquals("catalog-default", defaultRow?.providedModelId)
        }

    @Test
    fun `deleted legacy THINKING document is captured and leaves tombstone row`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            val providedPort = FakeEnabledModelsPort()
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                        legacyThinkingCapture = captureUseCase(providedPort),
                    ),
                )
            val snapshot =
                doc(
                    "THINKING",
                    mapOf(
                        "source" to "PROVIDED",
                        "provided_model_id" to "catalog-thinking",
                        "updated_at" to 7L,
                        "deleted" to true,
                    ),
                )
            val entity = localHandler.fromFirestore(snapshot)
            assertNotNull(entity)
            assertEquals(true, entity?.deleted)

            localHandler.upsertLocal(entity!!, snapshot, overwrite = false)

            assertEquals(setOf("catalog-thinking"), providedPort.getState().enabledModelIds)
            assertNull(dao.getDefault(ModelType.THINKING))
            val tombstone = dao.defaultsByModelType[ModelType.THINKING]
            assertEquals(true, tombstone?.deleted)
            // Already-deleted incoming converges: no re-pend, incoming
            // updated_at preserved (no push/pull churn).
            assertEquals(0, tombstone?.pendingSync)
            assertEquals(7L, tombstone?.updatedAt)
        }

    private fun thinkingSnapshot(
        updatedAt: Long = 7L,
        deleted: Boolean = false,
        providedModelId: String = "catalog-thinking",
    ): DocumentSnapshot =
        doc(
            "THINKING",
            mapOf(
                "source" to "PROVIDED",
                "provided_model_id" to providedModelId,
                "updated_at" to updatedAt,
                "deleted" to deleted,
            ),
        )

    @Test
    fun `second deleted THINKING pull after tombstone push does not re-pend`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            val providedPort = FakeEnabledModelsPort()
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                        legacyThinkingCapture = captureUseCase(providedPort),
                    ),
                )
            // First pull: live THINKING initiates the deletion.
            val liveSnapshot = thinkingSnapshot()
            val live = localHandler.fromFirestore(liveSnapshot)
            assertNotNull(live)
            localHandler.upsertLocal(live!!, liveSnapshot, overwrite = false)
            val tombstone = dao.defaultsByModelType[ModelType.THINKING]
            assertEquals(true, tombstone?.deleted)
            assertEquals(1, tombstone?.pendingSync)
            val pushedAt = tombstone?.updatedAt
            assertNotNull(pushedAt)

            // Simulate the tombstone push: claim, then mark synced.
            dao.claimPending()
            dao.markSynced(listOf(ModelType.THINKING))
            assertEquals(0, dao.defaultsByModelType[ModelType.THINKING]?.pendingSync)

            // Pull the pushed deleted document again: it must converge.
            val deletedSnapshot = thinkingSnapshot(updatedAt = pushedAt!!, deleted = true)
            val deleted = localHandler.fromFirestore(deletedSnapshot)
            assertNotNull(deleted)
            localHandler.upsertLocal(deleted!!, deletedSnapshot, overwrite = false)

            val row = dao.defaultsByModelType[ModelType.THINKING]
            assertEquals(true, row?.deleted)
            assertEquals(0, row?.pendingSync)
            assertEquals(pushedAt, row?.updatedAt)
        }

    @Test
    fun `older deleted THINKING document does not overwrite newer live local row`() =
        runTest {
            val dao = FakeDefaultModelsDao()
            dao.upsert(
                DefaultModelEntity(
                    modelType = ModelType.THINKING,
                    source = ModelSource.PROVIDED,
                    providedModelId = "catalog-thinking-local",
                    updatedAt = 100L,
                    pendingSync = 1,
                ),
            )
            val providedPort = FakeEnabledModelsPort()
            val localHandler =
                DefaultModelSyncHandler(
                    testSyncContext(
                        daos = testFirestoreSyncDaos(defaultModelsDao = dao),
                        loggingPort = loggingPort,
                        legacyThinkingCapture = captureUseCase(providedPort),
                    ),
                )
            val snapshot = thinkingSnapshot(deleted = true)
            val entity = localHandler.fromFirestore(snapshot)
            assertNotNull(entity)

            localHandler.upsertLocal(entity!!, snapshot, overwrite = false)

            // Capture of the incoming ids still ran.
            assertEquals(setOf("catalog-thinking"), providedPort.getState().enabledModelIds)
            // The newer live local row survived untouched.
            val row = dao.getDefault(ModelType.THINKING)
            assertNotNull(row)
            assertEquals(false, row?.deleted)
            assertEquals("catalog-thinking-local", row?.providedModelId)
            assertEquals(100L, row?.updatedAt)
            assertEquals(1, row?.pendingSync)
        }
}
