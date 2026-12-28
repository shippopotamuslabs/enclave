package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors

internal class StudioMediaSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: LibraryItemEntity) {
        ctx.daos.libraryItemDao.insertItem(entity)
    }

    suspend fun albumParentSkip(entity: LibraryItemEntity): UpsertLocalOutcome.Skipped? {
        val folderId = entity.folderId ?: return null
        return missingParentSkip(
            parentExists = ctx.daos.libraryFolderDao.existsByIdIncludingDeleted(folderId),
            entityKind = "StudioMedia",
            entityId = entity.id,
            parentKind = "StudioAlbum",
            parentId = folderId,
        )
    }

    /** Preserves local-only metadata and local device URI when merging a remote media record. */
    fun mergedMedia(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity?,
    ): LibraryItemEntity =
        entity.copy(
            localUri = resolveLocalUri(entity, existing),
            stagingRemoteUrl = existing?.stagingRemoteUrl ?: entity.stagingRemoteUrl,
            previewUri = existing?.previewUri ?: entity.previewUri,
            sizeBytes = existing?.sizeBytes ?: entity.sizeBytes,
            contentHash = existing?.contentHash ?: entity.contentHash,
            pinnedInLibrary = existing?.pinnedInLibrary ?: entity.pinnedInLibrary,
            pinnedToHistory = existing?.pinnedToHistory ?: entity.pinnedToHistory,
            lastOpenedAt = existing?.lastOpenedAt ?: entity.lastOpenedAt,
            pendingSync = 0,
        )

    private fun resolveLocalUri(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity?,
    ): String = if (decryptLocalUri(entity).isBlank()) existing?.localUri ?: entity.localUri else entity.localUri

    suspend fun applySameTimestamp(
        entity: LibraryItemEntity,
        existing: LibraryItemEntity,
    ) {
        val merged = mergedMedia(entity, existing)
        val mergedPlain = SensitiveEntityFieldEncryptors.decrypt(merged, ctx.sensitiveSelfHealer, null)
        val existingPlain = SensitiveEntityFieldEncryptors.decrypt(existing, ctx.sensitiveSelfHealer, null)
        if (mergedPlain != existingPlain.copy(pendingSync = 0)) {
            ctx.daos.libraryItemDao.insertItem(merged)
        }
    }

    private fun decryptLocalUri(entity: LibraryItemEntity): String =
        LibraryLegacyAadRegistry.decryptField(
            healer = ctx.sensitiveSelfHealer,
            binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "localUri", entity.id),
            value = entity.localUri,
        ) ?: ""
}
