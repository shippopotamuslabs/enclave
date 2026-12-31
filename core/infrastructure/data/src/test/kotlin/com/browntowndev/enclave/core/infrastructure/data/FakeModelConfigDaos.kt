package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelAssignmentView
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.UtilityModelId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeLocalModelConfigurationsDao : LocalModelConfigurationsDao {
    var claimedForSyncResult: List<LocalModelConfigurationEntity> = emptyList()

    val configurationsById = LinkedHashMap<LocalModelConfigurationId, LocalModelConfigurationEntity>()
    private val configurationsFlow = MutableStateFlow<List<LocalModelConfigurationEntity>>(emptyList())

    private fun publish() {
        configurationsFlow.value = configurationsById.values.toList()
    }

    private fun put(entity: LocalModelConfigurationEntity) {
        configurationsById[entity.id] = entity
        publish()
    }

    override suspend fun getAllForAsset(localModelId: LocalModelId): List<LocalModelConfigurationEntity> =
        configurationsById.values.filter { it.localModelId == localModelId && !it.deleted }

    override suspend fun getById(id: LocalModelConfigurationId): LocalModelConfigurationEntity? =
        configurationsById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: LocalModelConfigurationId): Boolean = configurationsById.containsKey(id)

    override suspend fun getByModelIdAndName(
        localModelId: LocalModelId,
        displayName: String,
    ): LocalModelConfigurationEntity? =
        configurationsById.values.firstOrNull {
            it.localModelId == localModelId && it.displayName == displayName && !it.deleted
        }

    override suspend fun upsert(entity: LocalModelConfigurationEntity) = put(entity)

    override suspend fun softDeleteById(
        id: LocalModelConfigurationId,
        timestamp: Long,
    ) {
        configurationsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<LocalModelConfigurationId>) {
        ids.forEach { id ->
            if (configurationsById[id]?.deleted == true) configurationsById.remove(id)
        }
        publish()
    }

    override suspend fun deleteAllForAsset(
        localModelId: LocalModelId,
        timestamp: Long,
    ) {
        configurationsById.values
            .filter { it.localModelId == localModelId }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        configurationsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<LocalModelConfigurationEntity> =
        if (configurationsById.isEmpty()) {
            claimedForSyncResult
        } else {
            configurationsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<LocalModelConfigurationId>) {
        ids.forEach { id ->
            configurationsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    /** Active (non-deleted) configurations, for cross-DAO EXISTS checks in [FakeLocalModelsDao]. */
    fun activeConfigurations(): List<LocalModelConfigurationEntity> = configurationsFlow.value.filter { !it.deleted }
}

class FakeLocalModelsDao : LocalModelsDao {
    var claimedForSyncResult: List<LocalModelEntity> = emptyList()

    /**
     * Configurations backing the EXISTS subqueries in [getAllActive] /
     * [getSoftDeletedModels]. Tests may set this directly or via [linkConfigurations].
     */
    var configurations: List<LocalModelConfigurationEntity> = emptyList()

    fun linkConfigurations(configurationsDao: FakeLocalModelConfigurationsDao) {
        configurations = configurationsDao.activeConfigurations()
    }

    val modelsById = LinkedHashMap<LocalModelId, LocalModelEntity>()
    private val modelsFlow = MutableStateFlow<List<LocalModelEntity>>(emptyList())

    private fun publish() {
        modelsFlow.value = modelsById.values.toList()
    }

    private fun put(entity: LocalModelEntity) {
        modelsById[entity.id] = entity
        publish()
    }

    private fun hasActiveConfiguration(modelId: LocalModelId): Boolean = configurations.any { it.localModelId == modelId && !it.deleted }

    override suspend fun getById(id: LocalModelId): LocalModelEntity? = modelsById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: LocalModelId): Boolean = modelsById.containsKey(id)

    override suspend fun getBySha256(sha256: String): LocalModelEntity? =
        modelsById.values.firstOrNull { it.sha256 == sha256 && !it.deleted }

    override suspend fun getAll(): List<LocalModelEntity> = modelsById.values.filter { !it.deleted }

    override suspend fun getAllActive(): List<LocalModelEntity> = modelsById.values.filter { !it.deleted && hasActiveConfiguration(it.id) }

    override fun observeAllActive(): Flow<List<LocalModelEntity>> =
        modelsFlow.map { models ->
            models.filter { !it.deleted && hasActiveConfiguration(it.id) }
        }

    override suspend fun getSoftDeletedModels(): List<LocalModelEntity> =
        modelsById.values.filter { !it.deleted && !hasActiveConfiguration(it.id) }

    override suspend fun upsert(entity: LocalModelEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun softDeleteById(
        id: LocalModelId,
        timestamp: Long,
    ) {
        modelsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<LocalModelId>) {
        ids.forEach { id ->
            if (modelsById[id]?.deleted == true) modelsById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        modelsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<LocalModelEntity> =
        if (modelsById.isEmpty()) {
            claimedForSyncResult
        } else {
            modelsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<LocalModelId>) {
        ids.forEach { id ->
            modelsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeUtilityModelsDao : UtilityModelsDao {
    var claimedForSyncResult: List<UtilityModelEntity> = emptyList()

    val modelsById = LinkedHashMap<UtilityModelId, UtilityModelEntity>()
    private val modelsFlow = MutableStateFlow<List<UtilityModelEntity>>(emptyList())

    private fun publish() {
        modelsFlow.value = modelsById.values.toList()
    }

    private fun put(entity: UtilityModelEntity) {
        modelsById[entity.id] = entity
        publish()
    }

    override suspend fun getById(id: UtilityModelId): UtilityModelEntity? = modelsById[id]?.takeUnless { it.deleted }

    override suspend fun getByUtilityType(utilityType: UtilityType): UtilityModelEntity? =
        modelsById.values.firstOrNull { it.utilityType == utilityType && !it.deleted }

    override suspend fun getBySha256(sha256: String): UtilityModelEntity? =
        modelsById.values.firstOrNull { it.sha256 == sha256 && !it.deleted }

    override suspend fun getAll(): List<UtilityModelEntity> = modelsById.values.filter { !it.deleted }

    override fun observeAllActive(): Flow<List<UtilityModelEntity>> = modelsFlow.map { models -> models.filter { !it.deleted } }

    override suspend fun upsert(entity: UtilityModelEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun softDeleteById(
        id: UtilityModelId,
        timestamp: Long,
    ) {
        modelsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun claimPending() {
        modelsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<UtilityModelEntity> =
        if (modelsById.isEmpty()) {
            claimedForSyncResult
        } else {
            modelsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<UtilityModelId>) {
        ids.forEach { id ->
            modelsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeApiCredentialsDao : ApiCredentialsDao {
    var claimedForSyncResult: List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<ApiCredentialsId>>()

    val credentialsById = LinkedHashMap<ApiCredentialsId, com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity>()
    private val credentialsFlow =
        MutableStateFlow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity>>(emptyList())

    private fun publish() {
        credentialsFlow.value = credentialsById.values.toList()
    }

    private fun put(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity) {
        credentialsById[entity.id] = entity
        publish()
    }

    private fun activeSorted() =
        credentialsById.values
            .filter { !it.deleted }
            .sortedByDescending { it.updatedAt }

    override fun observeAll(): Flow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity>> =
        credentialsFlow.map { activeSorted() }

    override suspend fun getAll(): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity> = activeSorted()

    override suspend fun getById(id: ApiCredentialsId): com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity? =
        credentialsById[id]?.takeUnless { it.deleted }

    override suspend fun getByIdIncludingDeleted(
        id: ApiCredentialsId,
    ): com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity? = credentialsById[id]

    override suspend fun getByCredentialAlias(
        credentialAlias: String,
    ): com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity? =
        credentialsById.values.firstOrNull { it.credentialAlias == credentialAlias && !it.deleted }

    override suspend fun getAllCredentialAliases(): List<String> = credentialsById.values.map { it.credentialAlias }

    override suspend fun releaseDeletedIdentityLocks(credentialAlias: String) {
        credentialsById.values
            .filter { entity -> entity.deleted && entity.credentialAlias == credentialAlias }
            .forEach { entity ->
                put(
                    entity.copy(
                        credentialAlias = "deleted-${entity.id.value}-${entity.credentialAlias}",
                    ),
                )
            }
    }

    override suspend fun insert(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun update(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity) {
        if (credentialsById.containsKey(entity.id)) put(entity)
    }

    override suspend fun upsert(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun softDeleteById(
        id: ApiCredentialsId,
        timestamp: Long,
    ) {
        credentialsById[id]?.let { entity ->
            put(
                entity.copy(
                    deleted = true,
                    pendingSync = 1,
                    updatedAt = timestamp,
                    credentialAlias = "deleted-${entity.id.value}-${entity.credentialAlias}",
                ),
            )
        }
    }

    override suspend fun purgeDeleted(ids: List<ApiCredentialsId>) {
        ids.forEach { id ->
            if (credentialsById[id]?.deleted == true) credentialsById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        credentialsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity> =
        if (credentialsById.isEmpty()) {
            claimedForSyncResult
        } else {
            credentialsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<ApiCredentialsId>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            credentialsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeApiModelConfigurationsDao : ApiModelConfigurationsDao {
    var claimedForSyncResult: List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity> = emptyList()

    val configurationsById =
        LinkedHashMap<ApiModelConfigurationId, com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity>()
    private val configurationsFlow =
        MutableStateFlow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity>>(emptyList())

    private fun publish() {
        configurationsFlow.value = configurationsById.values.toList()
    }

    private fun put(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity) {
        configurationsById[entity.id] = entity
        publish()
    }

    override fun observeAll(): Flow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity>> =
        configurationsFlow.map { configurations -> configurations.filter { !it.deleted } }

    override suspend fun getAllForCredentials(
        credentialsId: ApiCredentialsId,
    ): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity> =
        configurationsById.values.filter { it.apiCredentialsId == credentialsId && !it.deleted }

    override suspend fun getById(
        id: ApiModelConfigurationId,
    ): com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity? =
        configurationsById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: ApiModelConfigurationId): Boolean = configurationsById.containsKey(id)

    override suspend fun upsert(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity) = put(entity)

    override suspend fun softDeleteById(
        id: ApiModelConfigurationId,
        timestamp: Long,
    ) {
        configurationsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<ApiModelConfigurationId>) {
        ids.forEach { id ->
            if (configurationsById[id]?.deleted == true) configurationsById.remove(id)
        }
        publish()
    }

    override suspend fun deleteAllForCredentials(
        credentialsId: ApiCredentialsId,
        timestamp: Long,
    ) {
        configurationsById.values
            .filter { it.apiCredentialsId == credentialsId }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        configurationsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity> =
        if (configurationsById.isEmpty()) {
            claimedForSyncResult
        } else {
            configurationsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<ApiModelConfigurationId>) {
        ids.forEach { id ->
            configurationsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeDefaultModelsDao : DefaultModelsDao {
    var claimedForSyncResult: List<DefaultModelEntity> = emptyList()

    val defaultsByModelType = LinkedHashMap<ModelType, DefaultModelEntity>()
    private val defaultsFlow = MutableStateFlow<List<DefaultModelEntity>>(emptyList())

    private fun publish() {
        defaultsFlow.value = defaultsByModelType.values.toList()
    }

    private fun put(entity: DefaultModelEntity) {
        defaultsByModelType[entity.modelType] = entity
        publish()
    }

    override suspend fun getDefault(modelType: ModelType): DefaultModelEntity? = defaultsByModelType[modelType]?.takeUnless { it.deleted }

    override fun observeAll(): Flow<List<DefaultModelEntity>> = defaultsFlow.map { defaults -> defaults.filter { !it.deleted } }

    override fun observeAllWithDetails(): Flow<List<DefaultModelAssignmentView>> =
        defaultsFlow.map { defaults ->
            // Joined display fields stay null: the LEFT JOIN targets are other DAOs'
            // tables, which this fake does not own. Tests asserting joined names
            // belong on a real database (see DefaultModelRepositoryImplTest).
            defaults
                .filter { !it.deleted }
                .map { entity ->
                    DefaultModelAssignmentView(
                        modelType = entity.modelType,
                        localConfigId = entity.localConfigId,
                        apiConfigId = entity.apiConfigId,
                        localPresetName = null,
                        apiPresetName = null,
                        apiModelId = null,
                        localAssetName = null,
                        apiAssetName = null,
                        apiCredentialsId = null,
                        apiProviderName = null,
                        ttsProviderId = entity.ttsProviderId,
                        ttsAssetName = null,
                        ttsProviderName = null,
                        ttsVoiceName = null,
                        mediaProviderId = entity.mediaProviderId,
                        mediaAssetName = null,
                        mediaProviderName = null,
                        mediaModelName = null,
                        mediaCapability = null,
                        liveVoiceProviderId = entity.liveVoiceProviderId,
                        source = entity.source,
                        providedModelId = entity.providedModelId,
                    )
                }
        }

    override suspend fun getAll(): List<DefaultModelEntity> = defaultsByModelType.values.filter { !it.deleted }

    override suspend fun upsert(entity: DefaultModelEntity) = put(entity)

    override suspend fun softDeleteById(
        modelType: ModelType,
        timestamp: Long,
    ) {
        defaultsByModelType[modelType]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(modelTypes: List<ModelType>) {
        modelTypes.forEach { modelType ->
            if (defaultsByModelType[modelType]?.deleted == true) {
                defaultsByModelType.remove(modelType)
            }
        }
        publish()
    }

    override suspend fun claimPending() {
        defaultsByModelType.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<DefaultModelEntity> =
        if (defaultsByModelType.isEmpty()) {
            claimedForSyncResult
        } else {
            defaultsByModelType.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(modelTypes: List<ModelType>) {
        modelTypes.forEach { modelType ->
            defaultsByModelType[modelType]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}
