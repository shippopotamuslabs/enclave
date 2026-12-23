@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeDefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeTtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class DefaultModelParentGuardTest {
    private fun handler(
        defaultsDao: FakeDefaultModelsDao,
        localConfigsDao: FakeLocalModelConfigurationsDao = FakeLocalModelConfigurationsDao(),
        apiConfigsDao: FakeApiModelConfigurationsDao = FakeApiModelConfigurationsDao(),
        ttsDao: FakeTtsProviderDao = FakeTtsProviderDao(),
        mediaDao: FakeMediaProviderDao = FakeMediaProviderDao(),
        liveVoiceDao: FakeLiveVoiceProviderDao = FakeLiveVoiceProviderDao(),
    ) = DefaultModelSyncHandler(
        testSyncContext(
            daos =
                testFirestoreSyncDaos(
                    defaultModelsDao = defaultsDao,
                    localModelConfigurationsDao = localConfigsDao,
                    apiModelConfigurationsDao = apiConfigsDao,
                    ttsProviderDao = ttsDao,
                    mediaProviderDao = mediaDao,
                    liveVoiceProviderDao = liveVoiceDao,
                ),
        ),
    )

    private fun doc() = mockk<DocumentSnapshot>(relaxed = true)

    @Test
    fun `default model skips when local config parent is missing then applies after it lands`() =
        runTest {
            val defaultsDao = FakeDefaultModelsDao()
            val localConfigsDao = FakeLocalModelConfigurationsDao()
            val handler = handler(defaultsDao, localConfigsDao = localConfigsDao)
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.MAIN,
                    localConfigId = LocalModelConfigurationId("local-cfg-1"),
                    updatedAt = 1L,
                )

            val skipped = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && defaultsDao.defaultsByModelType.isEmpty(), "was $skipped")

            localConfigsDao.upsert(
                LocalModelConfigurationEntity(
                    id = LocalModelConfigurationId("local-cfg-1"),
                    localModelId = LocalModelId("model-1"),
                    displayName = "Fast",
                    updatedAt = 1L,
                ),
            )
            val applied = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && defaultsDao.defaultsByModelType.isNotEmpty(),
                "was $applied",
            )
        }

    @Test
    fun `default model skips when api config parent is missing then applies after it lands`() =
        runTest {
            val defaultsDao = FakeDefaultModelsDao()
            val apiConfigsDao = FakeApiModelConfigurationsDao()
            val handler = handler(defaultsDao, apiConfigsDao = apiConfigsDao)
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.MAIN,
                    apiConfigId = ApiModelConfigurationId("api-cfg-1"),
                    updatedAt = 1L,
                )

            val skipped = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && defaultsDao.defaultsByModelType.isEmpty(), "was $skipped")

            apiConfigsDao.upsert(
                ApiModelConfigurationEntity(
                    id = ApiModelConfigurationId("api-cfg-1"),
                    apiCredentialsId = ApiCredentialsId("cred-1"),
                    displayName = "A",
                    modelId = "m",
                    updatedAt = 1L,
                ),
            )
            val applied = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && defaultsDao.defaultsByModelType.isNotEmpty(),
                "was $applied",
            )
        }

    @Test
    fun `default model skips when tts provider parent is missing then applies after it lands`() =
        runTest {
            val defaultsDao = FakeDefaultModelsDao()
            val ttsDao = FakeTtsProviderDao()
            val handler = handler(defaultsDao, ttsDao = ttsDao)
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.MAIN,
                    ttsProviderId = TtsProviderId("tts-1"),
                    updatedAt = 1L,
                )

            val skipped = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && defaultsDao.defaultsByModelType.isEmpty(), "was $skipped")

            ttsDao.upsertTtsProvider(
                TtsProviderEntity(
                    id = "tts-1",
                    displayName = "T",
                    provider = ApiProvider.OPENAI,
                    voiceName = "v",
                    credentialAlias = "c",
                    updatedAt = 1L,
                ),
            )
            val applied = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && defaultsDao.defaultsByModelType.isNotEmpty(),
                "was $applied",
            )
        }

    @Test
    fun `default model skips when media provider parent is missing then applies after it lands`() =
        runTest {
            val defaultsDao = FakeDefaultModelsDao()
            val mediaDao = FakeMediaProviderDao()
            val handler = handler(defaultsDao, mediaDao = mediaDao)
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.MAIN,
                    mediaProviderId = MediaProviderId("media-1"),
                    updatedAt = 1L,
                )

            val skipped = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && defaultsDao.defaultsByModelType.isEmpty(), "was $skipped")

            mediaDao.upsert(
                MediaProviderEntity(
                    id = "media-1",
                    displayName = "M",
                    provider = ApiProvider.FAL,
                    capability = MediaCapability.IMAGE,
                    credentialAlias = "c",
                    updatedAt = 1L,
                ),
            )
            val applied = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && defaultsDao.defaultsByModelType.isNotEmpty(),
                "was $applied",
            )
        }

    @Test
    fun `default model skips when live voice provider parent is missing then applies after it lands`() =
        runTest {
            val defaultsDao = FakeDefaultModelsDao()
            val liveVoiceDao = FakeLiveVoiceProviderDao()
            val handler = handler(defaultsDao, liveVoiceDao = liveVoiceDao)
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.MAIN,
                    liveVoiceProviderId = LiveVoiceProviderId("live-1"),
                    updatedAt = 1L,
                )

            val skipped = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(skipped is UpsertLocalOutcome.Skipped && defaultsDao.defaultsByModelType.isEmpty(), "was $skipped")

            liveVoiceDao.upsertLiveVoiceProvider(
                LiveVoiceProviderEntity(
                    id = "live-1",
                    displayName = "L",
                    provider = ApiProvider.OPENAI,
                    voiceName = "v",
                    credentialAlias = "c",
                    updatedAt = 1L,
                ),
            )
            val applied = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(
                applied is UpsertLocalOutcome.Applied && defaultsDao.defaultsByModelType.isNotEmpty(),
                "was $applied",
            )
        }

    @Test
    fun `default model skips when sole parent id is blank`() =
        runTest {
            val defaultsDao = FakeDefaultModelsDao()
            val handler = handler(defaultsDao)
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.MAIN,
                    localConfigId = LocalModelConfigurationId(""),
                    updatedAt = 1L,
                )

            val outcome = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(
                outcome is UpsertLocalOutcome.Skipped && defaultsDao.defaultsByModelType.isEmpty(),
                "was $outcome",
            )
        }

    @Test
    fun `default model with present parent and null slots applies`() =
        runTest {
            val defaultsDao = FakeDefaultModelsDao()
            val localConfigsDao = FakeLocalModelConfigurationsDao()
            localConfigsDao.upsert(
                LocalModelConfigurationEntity(
                    id = LocalModelConfigurationId("local-cfg-1"),
                    localModelId = LocalModelId("model-1"),
                    displayName = "Fast",
                    updatedAt = 1L,
                ),
            )
            val handler = handler(defaultsDao, localConfigsDao = localConfigsDao)
            val entity =
                DefaultModelEntity(
                    modelType = ModelType.MAIN,
                    localConfigId = LocalModelConfigurationId("local-cfg-1"),
                    apiConfigId = null,
                    ttsProviderId = null,
                    mediaProviderId = null,
                    liveVoiceProviderId = null,
                    updatedAt = 1L,
                )

            val outcome = handler.upsertLocal(entity, doc(), overwrite = false)
            assertTrue(
                outcome is UpsertLocalOutcome.Applied && defaultsDao.defaultsByModelType.isNotEmpty(),
                "was $outcome",
            )
        }
}
