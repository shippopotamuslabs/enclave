package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.DecryptedFirestoreField
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.getDecryptedFirestoreField
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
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
        val json =
            when (val field = doc.getDecryptedFirestoreField(ctx, "json")) {
                is DecryptedFirestoreField.Value -> field.plaintext
                DecryptedFirestoreField.Absent,
                DecryptedFirestoreField.Failed,
                -> return null
            }
        val title =
            when (val field = doc.getDecryptedFirestoreField(ctx, "title")) {
                is DecryptedFirestoreField.Value -> field.plaintext
                DecryptedFirestoreField.Absent,
                DecryptedFirestoreField.Failed,
                -> return null
            }
        val author =
            when (val field = doc.getDecryptedFirestoreField(ctx, "author")) {
                is DecryptedFirestoreField.Value -> field.plaintext
                DecryptedFirestoreField.Absent -> null
                DecryptedFirestoreField.Failed -> return null
            }
        val messageIdStr = doc.getString("message_id") ?: return null
        val messageId = MessageId(messageIdStr)
        val chatId = doc.getString("chat_id")?.let(::ChatId)
        val targetFormatStr = doc.getString("target_format")
        val targetFormat =
            targetFormatStr?.let {
                runCatching { MimeType.valueOf(it) }.getOrNull()
            }
        val updatedAt = doc.getLong("updated_at") ?: 0L
        val plain =
            LibraryItemEntity(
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
                localUri = "",
                documentJson = json,
                author = author,
                targetFormat = targetFormat,
                updatedAt = updatedAt,
                deleted = doc.getBoolean("deleted") ?: false,
                pendingSync = 0,
            )
        return SensitiveEntityFieldEncryptors.encrypt(plain, ctx.sensitiveSelfHealer)
    }
}
