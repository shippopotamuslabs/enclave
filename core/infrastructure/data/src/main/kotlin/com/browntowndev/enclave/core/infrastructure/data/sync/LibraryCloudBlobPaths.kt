package com.browntowndev.enclave.core.infrastructure.data.sync

import com.browntowndev.enclave.application.port.sync.LibraryBlobLocation
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.browntowndev.enclave.domain.model.security.VaultAadContexts

/**
 * Canonical Firebase Storage object paths and AES-GCM AAD contexts for
 * encrypted `LibraryItem` blobs under the signed-in user's prefix.
 *
 * `STUDIO_MEDIA` keeps its legacy media path and `"StudioMediaEntity"` AAD
 * owner so existing cloud blobs stay readable.
 */
internal object LibraryCloudBlobPaths {
    fun primaryBlobPath(
        userId: String,
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): String =
        when (sourceKind) {
            LibrarySourceKind.STUDIO_MEDIA -> "users/$userId/media/$itemId"
            LibrarySourceKind.DOCGEN,
            LibrarySourceKind.CAC,
            -> "users/$userId/library/$itemId"
        }

    fun previewBlobPath(
        userId: String,
        itemId: String,
    ): String = "users/$userId/library/$itemId/preview"

    fun primaryBlobAad(
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): ByteArray =
        when (sourceKind) {
            LibrarySourceKind.STUDIO_MEDIA -> VaultAadContexts.cloudBlob("StudioMediaEntity", itemId)
            LibrarySourceKind.DOCGEN,
            LibrarySourceKind.CAC,
            -> VaultAadContexts.cloudBlob("LibraryItemEntity", itemId)
        }

    fun previewBlobAad(itemId: String): ByteArray = VaultAadContexts.cloudBlob("LibraryItemPreview", itemId)

    fun primaryBlobLocation(
        userId: String,
        itemId: String,
        sourceKind: LibrarySourceKind,
    ): LibraryBlobLocation =
        LibraryBlobLocation(
            path = primaryBlobPath(userId, itemId, sourceKind),
            aad = primaryBlobAad(itemId, sourceKind),
        )

    fun previewBlobLocation(
        userId: String,
        itemId: String,
    ): LibraryBlobLocation =
        LibraryBlobLocation(
            path = previewBlobPath(userId, itemId),
            aad = previewBlobAad(itemId),
        )
}
