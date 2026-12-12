package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingEntity
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus

/** Entity -> domain mapping for CAC chat bindings (ENC-388). The tombstone columns ([CacChatBindingEntity.pendingStop]) stay persistence-side. */
internal fun CacChatBindingEntity.toDomain(): CacChatBinding =
    CacChatBinding(
        chatId = chatId,
        sessionId = sessionId,
        daemonUrl = daemonUrl,
        environment = environment,
        project = project,
        status = storedStatus(),
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = updatedAt,
    )

/** Domain -> entity mapping; tombstone state is set explicitly by the lifecycle manager. */
internal fun CacChatBinding.toEntity(
    pendingStop: Boolean = false,
    stopRequestedAt: Long? = null,
): CacChatBindingEntity =
    CacChatBindingEntity(
        chatId = chatId,
        sessionId = sessionId,
        daemonUrl = daemonUrl,
        environment = environment,
        project = project,
        status = status.name,
        createdAt = createdAtEpochMs,
        updatedAt = updatedAtEpochMs,
        pendingStop = pendingStop,
        stopRequestedAt = stopRequestedAt,
    )

private fun CacChatBindingEntity.storedStatus(): CacSessionStatus =
    CacSessionStatus.entries.firstOrNull { it.name == status } ?: CacSessionStatus.UNKNOWN
