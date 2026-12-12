package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** DAO for [CacChatBindingEntity] (ENC-388). Entities only; domain mapping lives in the cac package mappers. */
@Dao
abstract class CacChatBindingDao {
    @Upsert
    abstract suspend fun upsert(entity: CacChatBindingEntity): Long

    @Query("SELECT * FROM cac_chat_bindings WHERE chat_id = :chatId")
    abstract fun observeByChatId(chatId: String): Flow<CacChatBindingEntity?>

    @Query("SELECT * FROM cac_chat_bindings WHERE chat_id = :chatId")
    abstract suspend fun getByChatId(chatId: String): CacChatBindingEntity?

    @Query("SELECT * FROM cac_chat_bindings ORDER BY created_at ASC")
    abstract suspend fun getAll(): List<CacChatBindingEntity>

    @Query(
        """
        SELECT * FROM cac_chat_bindings
        WHERE pending_stop = 1
        ORDER BY stop_requested_at ASC
        """,
    )
    abstract suspend fun getPendingStops(): List<CacChatBindingEntity>

    @Query(
        """
        UPDATE cac_chat_bindings
        SET status = :status, updated_at = :updatedAt
        WHERE chat_id = :chatId
        """,
    )
    abstract suspend fun updateStatus(
        chatId: String,
        status: String,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE cac_chat_bindings
        SET pending_stop = 1, stop_requested_at = :requestedAt, updated_at = :updatedAt
        WHERE chat_id = :chatId
        """,
    )
    abstract suspend fun markPendingStop(
        chatId: String,
        requestedAt: Long,
        updatedAt: Long,
    ): Int

    @Query("DELETE FROM cac_chat_bindings WHERE chat_id = :chatId")
    abstract suspend fun deleteByChatId(chatId: String): Int
}
