package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.library.toDomain
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import kotlinx.coroutines.CancellationException

/**
 * Shared ingest-preview step for repository write paths (ENC-1089): reloads
 * the just-written row, decrypts it, and runs preview generation. Best-effort
 * by contract: the row is already committed, so a locked vault or corrupt
 * stored value must never fail the ingest or skip later work.
 */
internal suspend fun generateLibraryPreviewForItemId(
    dao: LibraryItemDao,
    healer: SensitivePersistenceSelfHealer,
    generatePreview: GenerateLibraryPreviewUseCase,
    itemId: String,
) {
    try {
        val entity = dao.getItemById(itemId) ?: return
        val item = SensitiveEntityFieldEncryptors.decrypt(entity, healer, null).toDomain()
        generatePreview(item)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        // Preview is a derived asset; the committed row stays authoritative.
    }
}
