package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import kotlinx.coroutines.flow.Flow

// ENC-1433: Room @Dao surface mirrors the entity queries EnclaveDatabase registers; splitting it would rewire database access with no behavior change.
@Suppress("TooManyFunctions")
@Dao
interface ApiModelConfigurationsDao {
    @Query("SELECT * FROM api_model_configurations WHERE deleted = 0")
    fun observeAll(): Flow<List<ApiModelConfigurationEntity>>

    @Query("SELECT * FROM api_model_configurations WHERE api_credentials_id = :credentialsId AND deleted = 0")
    suspend fun getAllForCredentials(credentialsId: ApiCredentialsId): List<ApiModelConfigurationEntity>

    @Query("SELECT * FROM api_model_configurations WHERE id = :id AND deleted = 0")
    suspend fun getById(id: ApiModelConfigurationId): ApiModelConfigurationEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM api_model_configurations WHERE id = :id)")
    suspend fun existsByIdIncludingDeleted(id: ApiModelConfigurationId): Boolean

    @Upsert
    suspend fun upsert(entity: ApiModelConfigurationEntity)

    @Query("UPDATE api_model_configurations SET deleted = 1, pending_sync = 1, updated_at = :timestamp WHERE id = :id")
    suspend fun softDeleteById(
        id: ApiModelConfigurationId,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("DELETE FROM api_model_configurations WHERE id IN (:ids) AND deleted = 1")
    suspend fun purgeDeleted(ids: List<ApiModelConfigurationId>)

    @Query(
        """
        UPDATE api_model_configurations
        SET deleted = 1, pending_sync = 1, updated_at = :timestamp
        WHERE api_credentials_id = :credentialsId
        """,
    )
    suspend fun deleteAllForCredentials(
        credentialsId: ApiCredentialsId,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE api_model_configurations SET pending_sync = 2 WHERE pending_sync = 1")
    suspend fun claimPending()

    @Query("SELECT * FROM api_model_configurations WHERE pending_sync = 2")
    suspend fun getClaimedForSync(): List<ApiModelConfigurationEntity>

    @Query("UPDATE api_model_configurations SET pending_sync = 0 WHERE id IN (:ids) AND pending_sync = 2")
    suspend fun markSynced(ids: List<ApiModelConfigurationId>)
}
