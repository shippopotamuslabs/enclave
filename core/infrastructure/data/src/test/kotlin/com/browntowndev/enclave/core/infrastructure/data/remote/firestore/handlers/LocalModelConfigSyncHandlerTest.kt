@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot / FirebaseFirestore), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeLocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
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
