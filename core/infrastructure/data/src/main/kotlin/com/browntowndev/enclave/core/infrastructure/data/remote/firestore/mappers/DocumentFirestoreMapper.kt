package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.getEncryptedFieldForRoom
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.google.firebase.firestore.DocumentSnapshot

internal object DocumentFirestoreMapper {
    fun fromDocument(
        ctx: FirestoreSyncContext,
        doc: DocumentSnapshot,
    ): LibraryItemEntity? {
        val json = doc.getEncryptedFieldForRoom(ctx, "json", "LibraryItemEntity", "documentJson") ?: return null
        val title = doc.getEncryptedFieldForRoom(ctx, "title", "LibraryItemEntity", "title") ?: return null
        val messageIdStr = doc.getString("message_id") ?: return null
        val messageId = MessageId(messageIdStr)
        val chatId = doc.getString("chat_id")?.let(::ChatId)
        val targetFormatStr = doc.getString("target_format")
        val targetFormat =
            targetFormatStr?.let {
                runCatching { MimeType.valueOf(it) }.getOrNull()
            }
        val updatedAt = doc.getLong("updated_at") ?: 0L
        return LibraryItemEntity(
            id = doc.id,
            title = title,
            mimeType = LibraryMimeResolver.mimeTypeForArtifactFormat(targetFormat),
            segment = "DOCUMENTS",
            createdAt = doc.getLong("created_at") ?: 0L,
            modifiedAt = updatedAt,
            sourceKind = "DOCGEN",
            chatId = chatId,
            messageId = messageId,
            syncStatus = "LOCAL_ONLY",
            documentJson = json,
            author = doc.getEncryptedFieldForRoom(ctx, "author", "LibraryItemEntity", "author"),
            targetFormat = targetFormat,
            updatedAt = updatedAt,
            deleted = doc.getBoolean("deleted") ?: false,
            pendingSync = 0,
        )
    }
}
