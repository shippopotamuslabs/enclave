package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.config.firstNonBlankModelId
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * One stored string plus the AAD coordinates needed to decrypt it.
 * The view resolvers build these per assignment kind and decrypt
 * uniformly through [decryptRefOrNull].
 */
internal data class ViewFieldRef(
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
internal data class ViewKindRefs(
    val displayNameRef: ViewFieldRef? = null,
    val displayNameRaw: String? = null,
    val presetNameRef: ViewFieldRef? = null,
    val providerName: String? = null,
)

// ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class DefaultModelRepositoryImplDelegate(
    private val syncTrigger: CloudSyncTrigger,
    private val localModelConfigurationsDao: LocalModelConfigurationsDao,
    private val localModelsDao: LocalModelsDao,
    private val apiModelConfigurationsDao: ApiModelConfigurationsDao,
    private val apiCredentialsDao: ApiCredentialsDao,
    private val ttsProviderDao: TtsProviderDao,
    private val mediaProviderDao: MediaProviderDao,
    private val liveVoiceProviderDao: LiveVoiceProviderDao?,
    private val localEncryption: LocalDataEncryptionService,
) {
    internal data class AssignmentDetails(
        val displayName: String? = null,
        val providerName: String? = null,
        val presetName: String? = null,
        val modelId: String? = null,
    )

    fun triggerSync() = syncTrigger.trigger()

    suspend fun resolveAssignment(entity: DefaultModelEntity): DefaultModelAssignment {
        val details = resolveAssignmentDetails(entity)
        return DefaultModelAssignment(
            modelType = entity.modelType,
            localConfigId = entity.localConfigId,
            apiConfigId = entity.apiConfigId,
            ttsProviderId =
                entity.ttsProviderId
                    ?: ProvidedTtsAsset.ID.takeIf { entity.isProvidedTtsAssignment() },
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

    suspend fun resolveAssignmentDetails(entity: DefaultModelEntity): AssignmentDetails =
        when {
            entity.localConfigId != null -> resolveLocalAssignment(entity)
            entity.apiConfigId != null -> resolveApiAssignment(entity)
            entity.ttsProviderId != null -> resolveTtsAssignment(entity)
            entity.mediaProviderId != null -> resolveMediaAssignment(entity)
            entity.liveVoiceProviderId != null -> resolveLiveVoiceAssignment(entity)
            entity.isProvidedTtsAssignment() ->
                AssignmentDetails(
                    displayName = ProvidedTtsAsset.DISPLAY_NAME,
                    providerName = ProvidedTtsAsset.DISPLAY_NAME,
                )
            else -> AssignmentDetails()
        }

    suspend fun resolveLocalAssignment(entity: DefaultModelEntity): AssignmentDetails {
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

    suspend fun resolveApiAssignment(entity: DefaultModelEntity): AssignmentDetails {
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

    suspend fun resolveTtsAssignment(entity: DefaultModelEntity): AssignmentDetails {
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

    suspend fun resolveMediaAssignment(entity: DefaultModelEntity): AssignmentDetails {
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

    suspend fun resolveLiveVoiceAssignment(entity: DefaultModelEntity): AssignmentDetails {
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

    fun decryptField(
        stored: String,
        owner: String,
        field: String,
        entityId: String,
    ): String = localEncryption.decryptString(stored, AadContext(owner, field, entityId).toBytes())

    /** Used by [observeDefaults] so Room emissions cannot crash collectors while locked or mid-reconciliation. */
    fun decryptFieldOrNull(
        stored: String,
        owner: String,
        field: String,
        entityId: String,
    ): String? =
        runCatching {
            decryptField(stored, owner, field, entityId)
        }.getOrNull()
}

// ENC-1311: the Provided TTS assignment stored through the PROVIDED
// encoding (see DefaultModelRepositoryImpl.setDefault) decodes back to
// the synthetic provider id at the store boundary.
internal fun DefaultModelEntity.isProvidedTtsAssignment(): Boolean =
    modelType == ModelType.TTS &&
        source == ModelSource.PROVIDED &&
        providedModelId == ProvidedTtsAsset.ID.value
