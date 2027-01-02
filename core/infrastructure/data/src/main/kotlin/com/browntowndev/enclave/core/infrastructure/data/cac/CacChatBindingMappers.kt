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
        pendingStop = pendingStop,
        workdir = workdir,
        outboxDir = outboxDir,
        outboxGuidance = outboxGuidance,
        replacesItemId = replacesItemId,
        currentStateJson = currentStateJson,
        schemaJson = schemaJson,
        livingDocumentTitle = livingDocumentTitle,
    )

/** Domain -> entity mapping; [stopRequestedAt] is persistence-side bookkeeping preserved by the store. */
internal fun CacChatBinding.toEntity(
    pendingStop: Boolean = this.pendingStop,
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
        workdir = workdir,
        outboxDir = outboxDir,
        outboxGuidance = outboxGuidance,
        replacesItemId = replacesItemId,
        currentStateJson = currentStateJson,
        schemaJson = schemaJson,
        livingDocumentTitle = livingDocumentTitle,
    )

private fun CacChatBindingEntity.storedStatus(): CacSessionStatus =
    CacSessionStatus.entries.firstOrNull { it.name == status } ?: CacSessionStatus.UNKNOWN
