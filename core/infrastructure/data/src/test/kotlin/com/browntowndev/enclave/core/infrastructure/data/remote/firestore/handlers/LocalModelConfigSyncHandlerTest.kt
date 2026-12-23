@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot / FirebaseFirestore), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeLocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class LocalModelConfigSyncHandlerTest {
    private val localModelsDao = FakeLocalModelsDao()
    private val localModelConfigurationsDao = FakeLocalModelConfigurationsDao()
    private lateinit var handler: LocalModelConfigSyncHandler
    private lateinit var firestore: FirebaseFirestore

    @BeforeEach
    fun setup() {
        firestore = mockk(relaxed = true)
        handler = LocalModelConfigSyncHandler(createContext(firestore))
    }

    @Test
    fun `upsertLocal remaps cloud local_model_id to local sha256 row`() =
        runTest {
            val localModelId = LocalModelId("local-room-model-id")
            val cloudModelId = LocalModelId("cloud-model-doc-id")
            val configId = LocalModelConfigurationId("550e8400-e29b-41d4-a716-446655440002")

            localModelsDao.upsert(
                LocalModelEntity(
                    id = localModelId,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    huggingFaceModelName = "gemma",
                    remoteFilename = "gemma.litertlm",
                    localFilename = "gemma.litertlm",
                    sha256 = "sha-gemma",
                    sizeInBytes = 1L,
                ),
            )

            val modelDoc = mockk<DocumentSnapshot>(relaxed = true)
            every { modelDoc.exists() } returns true
            every { modelDoc.getString("sha256") } returns "sha-gemma"
            val modelRef = mockk<DocumentReference>(relaxed = true)
            every { modelRef.get() } returns Tasks.forResult(modelDoc)
            every { firestore.document("users/user-1/local_models/cloud-model-doc-id") } returns modelRef

            val remoteConfig =
                LocalModelConfigurationEntity(
                    id = configId,
                    localModelId = cloudModelId,
                    displayName = "Fast",
                    updatedAt = 2_000L,
                )

            handler.upsertLocal(remoteConfig, mockk(relaxed = true), overwrite = true)

            val stored = localModelConfigurationsDao.getById(configId)
            assertEquals(localModelId, stored?.localModelId)
        }

    @Test
    fun `upsertLocal skips when cloud model cannot be resolved then applies via sha remap after model lands`() =
        runTest {
            val localModelId = LocalModelId("local-room-model-id")
            val cloudModelId = LocalModelId("cloud-model-doc-id")
            val configId = LocalModelConfigurationId("550e8400-e29b-41d4-a716-446655440003")
            val remoteConfig =
                LocalModelConfigurationEntity(
                    id = configId,
                    localModelId = cloudModelId,
                    displayName = "Fast",
                    updatedAt = 2_000L,
                )

            stubCloudModelDoc(cloudModelId, exists = false, sha256 = null)
            val skipped = handler.upsertLocal(remoteConfig, mockk(relaxed = true), overwrite = true)
            assertTrue(
                skipped is UpsertLocalOutcome.Skipped && localModelConfigurationsDao.configurationsById.isEmpty(),
                "was $skipped",
            )

            localModelsDao.upsert(
                LocalModelEntity(
                    id = localModelId,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    huggingFaceModelName = "gemma",
                    remoteFilename = "gemma.litertlm",
                    localFilename = "gemma.litertlm",
                    sha256 = "sha-gemma",
                    sizeInBytes = 1L,
                ),
            )
            stubCloudModelDoc(cloudModelId, exists = true, sha256 = "sha-gemma")

            val applied = handler.upsertLocal(remoteConfig, mockk(relaxed = true), overwrite = true)
            val stored = localModelConfigurationsDao.getById(configId)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && stored?.localModelId == localModelId,
                "was $applied stored=$stored",
            )
        }

    @Test
    fun `upsertLocal applies unchanged when cloud model id already exists locally`() =
        runTest {
            val cloudModelId = LocalModelId("cloud-model-doc-id")
            val configId = LocalModelConfigurationId("550e8400-e29b-41d4-a716-446655440004")
            localModelsDao.upsert(
                LocalModelEntity(
                    id = cloudModelId,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    huggingFaceModelName = "gemma",
                    remoteFilename = "gemma.litertlm",
                    localFilename = "gemma.litertlm",
                    sha256 = "sha-gemma",
                    sizeInBytes = 1L,
                ),
            )
            val remoteConfig =
                LocalModelConfigurationEntity(
                    id = configId,
                    localModelId = cloudModelId,
                    displayName = "Fast",
                    updatedAt = 2_000L,
                )

            val outcome = handler.upsertLocal(remoteConfig, mockk(relaxed = true), overwrite = true)
            val stored = localModelConfigurationsDao.getById(configId)
            assertTrue(
                outcome is UpsertLocalOutcome.Applied && stored?.localModelId == cloudModelId,
                "was $outcome stored=$stored",
            )
        }

    @Test
    fun `upsertLocal skips when local_model_id is blank and cannot resolve`() =
        runTest {
            val configId = LocalModelConfigurationId("550e8400-e29b-41d4-a716-446655440005")
            val remoteConfig =
                LocalModelConfigurationEntity(
                    id = configId,
                    localModelId = LocalModelId(""),
                    displayName = "Fast",
                    updatedAt = 2_000L,
                )

            val outcome = handler.upsertLocal(remoteConfig, mockk(relaxed = true), overwrite = true)
            assertTrue(
                outcome is UpsertLocalOutcome.Skipped && localModelConfigurationsDao.configurationsById.isEmpty(),
                "was $outcome",
            )
        }

    @Test
    fun `upsertLocal applies when unresolved cloud model row exists soft-deleted`() =
        runTest {
            val cloudModelId = LocalModelId("cloud-model-doc-id")
            val configId = LocalModelConfigurationId("550e8400-e29b-41d4-a716-446655440006")
            localModelsDao.upsert(
                LocalModelEntity(
                    id = cloudModelId,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    huggingFaceModelName = "gemma",
                    remoteFilename = "gemma.litertlm",
                    localFilename = "gemma.litertlm",
                    sha256 = "sha-gemma",
                    sizeInBytes = 1L,
                    deleted = true,
                ),
            )
            stubCloudModelDoc(cloudModelId, exists = false, sha256 = null)
            val remoteConfig =
                LocalModelConfigurationEntity(
                    id = configId,
                    localModelId = cloudModelId,
                    displayName = "Fast",
                    updatedAt = 2_000L,
                )

            val outcome = handler.upsertLocal(remoteConfig, mockk(relaxed = true), overwrite = true)
            val stored = localModelConfigurationsDao.getById(configId)
            assertTrue(
                outcome is UpsertLocalOutcome.Applied && stored?.localModelId == cloudModelId,
                "was $outcome stored=$stored",
            )
        }

    private fun stubCloudModelDoc(
        cloudModelId: LocalModelId,
        exists: Boolean,
        sha256: String?,
    ) {
        val modelDoc = mockk<DocumentSnapshot>(relaxed = true)
        every { modelDoc.exists() } returns exists
        every { modelDoc.getString("sha256") } returns sha256
        val modelRef = mockk<DocumentReference>(relaxed = true)
        every { modelRef.get() } returns Tasks.forResult(modelDoc)
        every { firestore.document("users/user-1/local_models/${cloudModelId.value}") } returns modelRef
    }

    private fun createContext(firestore: FirebaseFirestore): FirestoreSyncContext =
        testSyncContext(
            firestore = firestore,
            daos =
                testFirestoreSyncDaos(
                    localModelsDao = localModelsDao,
                    localModelConfigurationsDao = localModelConfigurationsDao,
                ),
        )
}
