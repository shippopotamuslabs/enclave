package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.google.firebase.firestore.DocumentSnapshot

internal fun decryptLibraryItemField(
    ctx: FirestoreSyncContext,
    entityId: String,
    field: String,
    value: String?,
): String? =
    LibraryLegacyAadRegistry.decryptField(
        healer = ctx.sensitiveSelfHealer,
        binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, field, entityId),
        value = value,
    )

internal fun resolveMergedLocalUris(
    ctx: FirestoreSyncContext,
    entity: LibraryItemEntity,
    existing: LibraryItemEntity,
    doc: DocumentSnapshot,
): Pair<String, String?> {
    val hashChanged = doc.contains("content_hash") && entity.contentHash != existing.contentHash
    val incomingRemoteUrl = decryptLibraryItemField(ctx, entity.id, "remoteUrl", entity.remoteUrl)
    val existingRemoteUrl = decryptLibraryItemField(ctx, entity.id, "remoteUrl", existing.remoteUrl)
    val incomingPreviewUrl = decryptLibraryItemField(ctx, entity.id, "remotePreviewUrl", entity.remotePreviewUrl)
    val existingPreviewUrl = decryptLibraryItemField(ctx, entity.id, "remotePreviewUrl", existing.remotePreviewUrl)
    val primaryChanged = hashChanged || (incomingRemoteUrl != null && incomingRemoteUrl != existingRemoteUrl)
    val previewChanged = hashChanged || (incomingPreviewUrl != null && incomingPreviewUrl != existingPreviewUrl)
    val localUri =
        if (primaryChanged) {
            LibraryLegacyAadRegistry.encryptField(
                healer = ctx.sensitiveSelfHealer,
                binding = RoomFieldBinding(LibraryLegacyAadRegistry.ITEM_OWNER, "localUri", entity.id),
                value = "",
            ) ?: ""
        } else {
            existing.localUri
        }
    val previewUri = if (previewChanged) null else existing.previewUri
    return localUri to previewUri
}

internal fun resolvePreservedLocalUri(
    ctx: FirestoreSyncContext,
    entity: LibraryItemEntity,
    existing: LibraryItemEntity,
    doc: DocumentSnapshot,
): String {
    val existingRemote = decryptLibraryItemField(ctx, existing.id, "remoteUrl", existing.remoteUrl)
    val incomingRemote = decryptLibraryItemField(ctx, entity.id, "remoteUrl", entity.remoteUrl)
    val hashChanged = doc.contains("content_hash") && entity.contentHash != existing.contentHash
    val remoteReplaced = existingRemote != null && incomingRemote != null && incomingRemote != existingRemote
    if (hashChanged || remoteReplaced) return entity.localUri
    val existingPlain = decryptLibraryItemField(ctx, existing.id, "localUri", existing.localUri)
    if (!existingPlain.isNullOrBlank() && (existingPlain.startsWith("file://") || existingPlain.startsWith("content://"))) {
        return existing.localUri
    }
    return if (decryptLibraryItemField(ctx, entity.id, "localUri", entity.localUri).isNullOrBlank()) existing.localUri else entity.localUri
}
