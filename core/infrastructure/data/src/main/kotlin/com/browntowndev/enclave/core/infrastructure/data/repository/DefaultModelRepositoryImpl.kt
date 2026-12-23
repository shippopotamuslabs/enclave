package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelAssignmentView
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.firstNonBlankModelId
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultModelRepositoryImpl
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
        private fun triggerSync() = syncTrigger.trigger()

        override suspend fun getDefault(modelType: ModelType): DefaultModelAssignment? {
            val entity = defaultModelsDao.getDefault(modelType) ?: return null
            return resolveAssignment(entity)
        }

        override fun observeDefaults(): Flow<List<DefaultModelAssignment>> =
            defaultModelsDao.observeAllWithDetails().map { views ->
                views.mapNotNull { view ->
                    runCatching { view.toDomain() }.getOrNull()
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
                    is DefaultModelTarget.Tts ->
                        DefaultModelEntity(
                            modelType = modelType,
                            ttsProviderId = target.providerId,
                            pendingSync = 1,
                        )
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
            triggerSync()
        }

        override suspend fun clearDefault(modelType: ModelType) {
            defaultModelsDao.softDeleteById(modelType)
            triggerSync()
        }

        private data class AssignmentDetails(
            val displayName: String? = null,
            val providerName: String? = null,
            val presetName: String? = null,
            val modelId: String? = null,
        )

        /**
         * One stored string plus the AAD coordinates needed to decrypt it.
         * The view resolvers build these per assignment kind and decrypt
         * uniformly through [decryptRefOrNull].
         */
        private data class ViewFieldRef(
            val stored: String,
            val owner: String,
            val field: String,
            val entityId: String,
        )

        /**
         * Per-kind view name references, resolved once per assignment view.
         * Display name is normally a decrypt ref; the local kind keeps its
         * raw [displayNameRaw] value instead (never decrypted, current
         * behavior), and [providerName] is already resolved because provider
         * names are never encrypted.
         */
        private data class ViewKindRefs(
            val displayNameRef: ViewFieldRef? = null,
            val displayNameRaw: String? = null,
            val presetNameRef: ViewFieldRef? = null,
            val providerName: String? = null,
        )

        private suspend fun resolveAssignment(entity: DefaultModelEntity): DefaultModelAssignment {
            val details = resolveAssignmentDetails(entity)
            return DefaultModelAssignment(
                modelType = entity.modelType,
                localConfigId = entity.localConfigId,
                apiConfigId = entity.apiConfigId,
                ttsProviderId = entity.ttsProviderId,
                mediaProviderId = entity.mediaProviderId,
                liveVoiceProviderId = entity.liveVoiceProviderId,
                displayName = details.displayName,
                providerName = details.providerName,
                presetName = details.presetName,
                modelId = firstNonBlankModelId(details.modelId, entity.providedModelId),
                source = entity.source,
                providedModelId = entity.providedModelId,
            )
        }

        private suspend fun resolveAssignmentDetails(entity: DefaultModelEntity): AssignmentDetails =
            when {
                entity.localConfigId != null -> resolveLocalAssignment(entity)
                entity.apiConfigId != null -> resolveApiAssignment(entity)
                entity.ttsProviderId != null -> resolveTtsAssignment(entity)
                entity.mediaProviderId != null -> resolveMediaAssignment(entity)
                entity.liveVoiceProviderId != null -> resolveLiveVoiceAssignment(entity)
                else -> AssignmentDetails()
            }

        private suspend fun resolveLocalAssignment(entity: DefaultModelEntity): AssignmentDetails {
            val localConfigId = entity.localConfigId ?: return AssignmentDetails()
            val config = localModelConfigurationsDao.getById(localConfigId) ?: return AssignmentDetails()
            val model = localModelsDao.getById(config.localModelId)
            return AssignmentDetails(
                displayName =
                    model?.displayName?.takeIf { it.isNotBlank() }
                        ?: model?.huggingFaceModelName,
                providerName = "Local",
                presetName =
                    decryptFieldOrNull(
                        stored = config.displayName,
                        owner = "LocalModelConfigurationEntity",
                        field = "displayName",
                        entityId = config.id.value,
                    ),
            )
        }

        private suspend fun resolveApiAssignment(entity: DefaultModelEntity): AssignmentDetails {
            val apiConfigId = entity.apiConfigId ?: return AssignmentDetails()
            val config = apiModelConfigurationsDao.getById(apiConfigId) ?: return AssignmentDetails()
            val creds = apiCredentialsDao.getById(config.apiCredentialsId) ?: return AssignmentDetails()
            return AssignmentDetails(
                displayName =
                    decryptFieldOrNull(
                        stored = creds.displayName,
                        owner = "ApiCredentialsEntity",
                        field = "displayName",
                        entityId = creds.id.value,
                    ),
                providerName = creds.provider.displayName,
                presetName =
                    decryptFieldOrNull(
                        stored = config.displayName,
                        owner = "ApiModelConfigurationEntity",
                        field = "displayName",
                        entityId = config.id.value,
                    ),
                modelId = config.modelId.takeIf { it.isNotBlank() },
            )
        }

        private suspend fun resolveTtsAssignment(entity: DefaultModelEntity): AssignmentDetails {
            val ttsProviderId = entity.ttsProviderId ?: return AssignmentDetails()
            val ttsProvider = ttsProviderDao.getTtsProvider(ttsProviderId.value) ?: return AssignmentDetails()
            return AssignmentDetails(
                displayName =
                    decryptFieldOrNull(
                        stored = ttsProvider.displayName,
                        owner = "TtsProviderEntity",
                        field = "displayName",
                        entityId = ttsProvider.id,
                    ),
                providerName = ttsProvider.provider.displayName,
                presetName =
                    decryptFieldOrNull(
                        stored = ttsProvider.voiceName,
                        owner = "TtsProviderEntity",
                        field = "voiceName",
                        entityId = ttsProvider.id,
                    ),
            )
        }

        private suspend fun resolveMediaAssignment(entity: DefaultModelEntity): AssignmentDetails {
            val mediaProviderId = entity.mediaProviderId ?: return AssignmentDetails()
            val mediaProvider = mediaProviderDao.getMediaProvider(mediaProviderId.value) ?: return AssignmentDetails()
            return AssignmentDetails(
                displayName =
                    decryptFieldOrNull(
                        stored = mediaProvider.displayName,
                        owner = "MediaProviderEntity",
                        field = "displayName",
                        entityId = mediaProvider.id,
                    ),
                providerName = mediaProvider.provider.displayName,
                presetName =
                    mediaProvider.modelName?.let { modelName ->
                        decryptFieldOrNull(
                            stored = modelName,
                            owner = "MediaProviderEntity",
                            field = "modelName",
                            entityId = mediaProvider.id,
                        )
                    },
            )
        }

        private suspend fun resolveLiveVoiceAssignment(entity: DefaultModelEntity): AssignmentDetails {
            val liveVoiceProviderId = entity.liveVoiceProviderId ?: return AssignmentDetails()
            val liveVoiceProvider =
                liveVoiceProviderDao?.getLiveVoiceProvider(liveVoiceProviderId.value) ?: return AssignmentDetails()
            return AssignmentDetails(
                displayName =
                    decryptFieldOrNull(
                        stored = liveVoiceProvider.displayName,
                        owner = "LiveVoiceProviderEntity",
                        field = "displayName",
                        entityId = liveVoiceProvider.id,
                    ),
                providerName = liveVoiceProvider.provider.displayName,
                presetName =
                    decryptFieldOrNull(
                        stored = liveVoiceProvider.voiceName,
                        owner = "LiveVoiceProviderEntity",
                        field = "voiceName",
                        entityId = liveVoiceProvider.id,
                    ),
            )
        }

        private fun DefaultModelAssignmentView.toDomain(): DefaultModelAssignment {
            val refs = viewKindRefs()
            return DefaultModelAssignment(
                modelType = modelType,
                localConfigId = localConfigId,
                apiConfigId = apiConfigId,
                ttsProviderId = ttsProviderId,
                mediaProviderId = mediaProviderId,
                liveVoiceProviderId = liveVoiceProviderId,
                displayName = resolveViewDisplayName(refs),
                presetName = resolveViewPresetName(refs),
                modelId = resolveViewModelId(),
                source = source,
                providedModelId = providedModelId,
                providerName = resolveViewProviderName(refs),
            )
        }

        private fun DefaultModelAssignmentView.resolveViewModelId(): String? =
            firstNonBlankModelId(apiModelId, providedModelId)

        /**
         * The assignment kind for view names, resolved once per view. The
         * per-field helpers below dispatch on this kind rather than each
         * repeating the five-way null checks (which pushed the combined
         * function over the cyclomatic threshold); decryption still happens
         * uniformly in [decryptRefOrNull], and the local display name stays
         * raw.
         */
        private enum class ViewKind {
            LOCAL,
            API,
            TTS,
            MEDIA,
            LIVE_VOICE,
            UNKNOWN,
        }

        private fun DefaultModelAssignmentView.viewKind(): ViewKind =
            when {
                localConfigId != null -> ViewKind.LOCAL
                apiConfigId != null -> ViewKind.API
                ttsProviderId != null -> ViewKind.TTS
                mediaProviderId != null -> ViewKind.MEDIA
                liveVoiceProviderId != null -> ViewKind.LIVE_VOICE
                else -> ViewKind.UNKNOWN
            }

        private fun DefaultModelAssignmentView.viewKindRefs(): ViewKindRefs {
            val kind = viewKind()
            return ViewKindRefs(
                displayNameRef = displayNameRefFor(kind),
                displayNameRaw = if (kind == ViewKind.LOCAL) localAssetName else null,
                presetNameRef = presetNameRefFor(kind),
                providerName = providerNameFor(kind),
            )
        }

        private fun DefaultModelAssignmentView.displayNameRefFor(kind: ViewKind): ViewFieldRef? =
            when (kind) {
                ViewKind.LOCAL, ViewKind.UNKNOWN -> null
                ViewKind.API ->
                    viewFieldRef(
                        stored = apiAssetName,
                        owner = "ApiCredentialsEntity",
                        field = "displayName",
                        entityId = apiCredentialsId?.value,
                    )
                ViewKind.TTS ->
                    viewFieldRef(
                        stored = ttsAssetName,
                        owner = "TtsProviderEntity",
                        field = "displayName",
                        entityId = ttsProviderId?.value,
                    )
                ViewKind.MEDIA ->
                    viewFieldRef(
                        stored = mediaAssetName,
                        owner = "MediaProviderEntity",
                        field = "displayName",
                        entityId = mediaProviderId?.value,
                    )
                ViewKind.LIVE_VOICE ->
                    viewFieldRef(
                        stored = liveVoiceAssetName,
                        owner = "LiveVoiceProviderEntity",
                        field = "displayName",
                        entityId = liveVoiceProviderId?.value,
                    )
            }

        private fun DefaultModelAssignmentView.presetNameRefFor(kind: ViewKind): ViewFieldRef? =
            when (kind) {
                ViewKind.UNKNOWN -> null
                ViewKind.LOCAL ->
                    viewFieldRef(
                        stored = localPresetName,
                        owner = "LocalModelConfigurationEntity",
                        field = "displayName",
                        entityId = localConfigId?.value,
                    )
                ViewKind.API ->
                    viewFieldRef(
                        stored = apiPresetName,
                        owner = "ApiModelConfigurationEntity",
                        field = "displayName",
                        entityId = apiConfigId?.value,
                    )
                ViewKind.TTS ->
                    viewFieldRef(
                        stored = ttsVoiceName,
                        owner = "TtsProviderEntity",
                        field = "voiceName",
                        entityId = ttsProviderId?.value,
                    )
                ViewKind.MEDIA ->
                    viewFieldRef(
                        stored = mediaModelName,
                        owner = "MediaProviderEntity",
                        field = "modelName",
                        entityId = mediaProviderId?.value,
                    )
                ViewKind.LIVE_VOICE ->
                    viewFieldRef(
                        stored = liveVoiceVoiceName,
                        owner = "LiveVoiceProviderEntity",
                        field = "voiceName",
                        entityId = liveVoiceProviderId?.value,
                    )
            }

        private fun DefaultModelAssignmentView.providerNameFor(kind: ViewKind): String? =
            when (kind) {
                ViewKind.LOCAL -> "Local"
                ViewKind.API -> apiProviderName?.displayName
                ViewKind.TTS -> ttsProviderName?.displayName
                ViewKind.MEDIA -> mediaProviderName?.displayName
                ViewKind.LIVE_VOICE -> liveVoiceProviderName?.displayName
                ViewKind.UNKNOWN -> null
            }

        private fun viewFieldRef(
            stored: String?,
            owner: String,
            field: String,
            entityId: String?,
        ): ViewFieldRef? =
            stored?.let { storedValue ->
                entityId?.let { idValue ->
                    ViewFieldRef(
                        stored = storedValue,
                        owner = owner,
                        field = field,
                        entityId = idValue,
                    )
                }
            }

        private fun decryptRefOrNull(ref: ViewFieldRef?): String? =
            ref?.let {
                decryptFieldOrNull(
                    stored = it.stored,
                    owner = it.owner,
                    field = it.field,
                    entityId = it.entityId,
                )
            }

        private fun resolveViewDisplayName(refs: ViewKindRefs): String? =
            decryptRefOrNull(refs.displayNameRef) ?: refs.displayNameRaw

        private fun resolveViewPresetName(refs: ViewKindRefs): String? =
            decryptRefOrNull(refs.presetNameRef)

        private fun resolveViewProviderName(refs: ViewKindRefs): String? =
            refs.providerName

        private fun decryptField(
            stored: String,
            owner: String,
            field: String,
            entityId: String,
        ): String = localEncryption.decryptString(stored, AadContext(owner, field, entityId).toBytes())

        /** Used by [observeDefaults] so Room emissions cannot crash collectors while locked or mid-reconciliation. */
        private fun decryptFieldOrNull(
            stored: String,
            owner: String,
            field: String,
            entityId: String,
        ): String? =
            runCatching {
                decryptField(stored, owner, field, entityId)
            }.getOrNull()
    }
