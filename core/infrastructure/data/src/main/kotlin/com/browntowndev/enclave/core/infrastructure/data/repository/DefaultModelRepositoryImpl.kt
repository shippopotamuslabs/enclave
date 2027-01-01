package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultModelRepositoryImpl
    // ENC-1433: Hilt @Inject constructor; each parameter is a distinct injected port, DAO, or use case, so grouping would hide the DI graph.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val syncTrigger: CloudSyncTrigger,
        private val defaultModelsDao: DefaultModelsDao,
        private val localModelConfigurationsDao: LocalModelConfigurationsDao,
        private val localModelsDao: LocalModelsDao,
        private val apiModelConfigurationsDao: ApiModelConfigurationsDao,
        private val apiCredentialsDao: ApiCredentialsDao,
        private val ttsProviderDao: TtsProviderDao,
        private val mediaProviderDao: MediaProviderDao,
        private val liveVoiceProviderDao: LiveVoiceProviderDao? = null,
        private val localEncryption: LocalDataEncryptionService,
    ) : DefaultModelPort {
        private val delegate =
            DefaultModelRepositoryImplDelegate(
                syncTrigger = syncTrigger,
                localModelConfigurationsDao = localModelConfigurationsDao,
                localModelsDao = localModelsDao,
                apiModelConfigurationsDao = apiModelConfigurationsDao,
                apiCredentialsDao = apiCredentialsDao,
                ttsProviderDao = ttsProviderDao,
                mediaProviderDao = mediaProviderDao,
                liveVoiceProviderDao = liveVoiceProviderDao,
                localEncryption = localEncryption,
            )
        private val viewDisplayDelegate = DefaultModelRepositoryImplViewDisplayDelegate(delegate = delegate)
        private val viewDelegate = DefaultModelRepositoryImplViewDelegate(viewDisplayDelegate = viewDisplayDelegate)

        override suspend fun getDefault(modelType: ModelType): DefaultModelAssignment? {
            val entity = defaultModelsDao.getDefault(modelType) ?: return null
            return delegate.resolveAssignment(entity)
        }

        override fun observeDefaults(): Flow<List<DefaultModelAssignment>> =
            defaultModelsDao.observeAllWithDetails().map { views ->
                views.mapNotNull { view ->
                    runCatching { viewDelegate.toDomain(view) }.getOrNull()
                }
            }

        override suspend fun setDefault(
            modelType: ModelType,
            target: DefaultModelTarget,
        ) {
            val entity =
                when (target) {
                    is DefaultModelTarget.Local ->
                        DefaultModelEntity(
                            modelType = modelType,
                            localConfigId = target.configId,
                            pendingSync = 1,
                        )
                    is DefaultModelTarget.Api ->
                        DefaultModelEntity(
                            modelType = modelType,
                            apiConfigId = target.configId,
                            pendingSync = 1,
                        )
                    // ENC-1311: the synthetic Provided TTS id has no
                    // tts_providers row, so storing it in the FK-bound
                    // tts_provider_id column fails the upsert. Persist it
                    // through the PROVIDED encoding (catalog id only, no
                    // FK) and decode it back at the read boundary.
                    is DefaultModelTarget.Tts ->
                        if (ProvidedTtsAsset.isProvidedTts(target.providerId)) {
                            DefaultModelEntity(
                                modelType = modelType,
                                source = ModelSource.PROVIDED,
                                providedModelId = ProvidedTtsAsset.ID.value,
                                pendingSync = 1,
                            )
                        } else {
                            DefaultModelEntity(
                                modelType = modelType,
                                ttsProviderId = target.providerId,
                                pendingSync = 1,
                            )
                        }
                    is DefaultModelTarget.Media ->
                        DefaultModelEntity(
                            modelType = modelType,
                            mediaProviderId = target.providerId,
                            pendingSync = 1,
                        )
                    is DefaultModelTarget.LiveVoice ->
                        DefaultModelEntity(
                            modelType = modelType,
                            liveVoiceProviderId = target.providerId,
                            pendingSync = 1,
                        )
                    is DefaultModelTarget.Provided ->
                        DefaultModelEntity(
                            modelType = modelType,
                            source = ModelSource.PROVIDED,
                            providedModelId = target.catalogId,
                            pendingSync = 1,
                        )
                }
            defaultModelsDao.upsert(entity)
            delegate.triggerSync()
        }

        override suspend fun clearDefault(modelType: ModelType) {
            defaultModelsDao.softDeleteById(modelType)
            delegate.triggerSync()
        }
    }
