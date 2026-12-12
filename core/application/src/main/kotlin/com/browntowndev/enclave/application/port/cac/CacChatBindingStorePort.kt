package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import kotlinx.coroutines.flow.Flow

/**
 * Persistence for CAC chat bindings (ENC-388), implemented in
 * :core:infrastructure:data over Room. The lifecycle service owns binding
 * policy; this port owns storage mechanics only.
 */
interface CacChatBindingStorePort {
    suspend fun get(chatId: String): CacChatBinding?

    fun observe(chatId: String): Flow<CacChatBinding?>

    suspend fun upsert(binding: CacChatBinding)

    suspend fun delete(chatId: String)

    /** Marks the binding as tombstoned: a deferred stop retry is outstanding. */
    suspend fun markPendingStop(
        chatId: String,
        requestedAtEpochMs: Long,
    )

    suspend fun listAll(): List<CacChatBinding>
}
