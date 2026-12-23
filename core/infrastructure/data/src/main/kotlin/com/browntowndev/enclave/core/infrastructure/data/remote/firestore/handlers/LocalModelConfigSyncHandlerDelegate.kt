package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.tasks.await

internal class LocalModelConfigSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: LocalModelConfigurationEntity) {
        ctx.daos.localModelConfigurationsDao.upsert(entity)
    }

    /**
     * After a data wipe this device may register a model under a new Room id (sha256 dedup)
     * while Firestore configs still reference the cloud document id in [local_model_id].
     */
    suspend fun resolveLocalModelId(cloudModelId: LocalModelId): LocalModelId {
        if (cloudModelId.value.isBlank() || ctx.daos.localModelsDao.getById(cloudModelId) != null) {
            return cloudModelId
        }
        val userId = ctx.userIdProvider() ?: return cloudModelId
        val snapshot =
            ctx.firestore
                .document("users/$userId/local_models/${cloudModelId.value}")
                .get()
                .await()
        val sha256 =
            snapshot
                .takeIf { it.exists() }
                ?.getString("sha256")
                ?.takeIf { it.isNotBlank() }
        return sha256?.let {
            ctx.daos.localModelsDao
                .getBySha256(it)
                ?.id
        } ?: cloudModelId
    }
}

internal fun DocumentSnapshot.doubleOrDefault(
    key: String,
    defaultValue: Double,
): Double = getDouble(key) ?: defaultValue

internal fun DocumentSnapshot.intOrDefault(
    key: String,
    defaultValue: Int,
): Int = getLong(key)?.toInt() ?: defaultValue

internal fun DocumentSnapshot.longOrDefault(
    key: String,
    defaultValue: Long,
): Long = getLong(key) ?: defaultValue

internal fun DocumentSnapshot.booleanOrDefault(
    key: String,
    defaultValue: Boolean,
): Boolean = getBoolean(key) ?: defaultValue

internal fun DocumentSnapshot.reasoningBudgetOrDefault(contextWindow: Int): Int =
    getLong("reasoning_budget")?.toInt()
        ?: LocalModelConfiguration.defaultReasoningBudget(contextWindow)
