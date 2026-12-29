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
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.google.firebase.firestore.DocumentSnapshot

internal object DocumentFirestoreMapper {
    fun fromDocument(
        ctx: FirestoreSyncContext,
        doc: DocumentSnapshot,
    ): LibraryItemEntity? {
        val decrypted = decryptFields(ctx, doc) ?: return null
        val sourceKind = doc.getString("source_kind")?.takeIf { it.isNotBlank() } ?: LibrarySourceKind.DOCGEN.name
        val messageIdStr = doc.getString("message_id")
        if (!hasRequiredDocgenFields(sourceKind, decrypted, messageIdStr)) return null
        val plain = buildPlainEntity(doc, decrypted, sourceKind, messageIdStr)
        return SensitiveEntityFieldEncryptors.encrypt(plain, ctx.sensitiveSelfHealer)
    }

    private fun hasRequiredDocgenFields(
        sourceKind: String,
        decrypted: DecryptedDocumentFields,
        messageIdStr: String?,
    ): Boolean {
        val isLegacyDocgenJsonOnly = sourceKind == LibrarySourceKind.DOCGEN.name && decrypted.remoteUrl.isNullOrBlank()
        return !isLegacyDocgenJsonOnly || (decrypted.json != null && messageIdStr != null)
    }

    private fun buildPlainEntity(
        doc: DocumentSnapshot,
        decrypted: DecryptedDocumentFields,
        sourceKind: String,
        messageIdStr: String?,
    ): LibraryItemEntity {
        val targetFormat = parseTargetFormat(doc)
        val mimeType =
            doc.getString("mime_type")?.takeIf { it.isNotBlank() }
                ?: LibraryMimeResolver.mimeTypeForArtifactFormat(targetFormat)
        val updatedAt = doc.getLong("updated_at") ?: 0L
        return LibraryItemEntity(
            id = doc.id,
            title = decrypted.title,
            mimeType = mimeType,
            sizeBytes = doc.getLong("size_bytes") ?: 0L,
            contentHash = doc.getString("content_hash"),
            segment = LibrarySegment.DOCUMENTS.name,
            folderId = doc.getString("folder_id"),
            pinnedInLibrary = doc.getBoolean("pinned_in_library") ?: false,
            pinnedToHistory = doc.getBoolean("pinned_to_history") ?: false,
            createdAt = doc.getLong("created_at") ?: 0L,
            modifiedAt = updatedAt,
            sourceKind = sourceKind,
            chatId = doc.getString("chat_id")?.let(::ChatId),
            messageId = messageIdStr?.let(::MessageId),
            sessionId = doc.getString("session_id"),
            syncStatus = if (!decrypted.remoteUrl.isNullOrBlank()) "UPLOADED" else "LOCAL_ONLY",
            localUri = "",
            remoteUrl = decrypted.remoteUrl,
            remotePreviewUrl = decrypted.remotePreviewUrl,
            isInteractiveHtml = doc.getBoolean("is_interactive_html") ?: false,
            documentJson = decrypted.json,
            author = decrypted.author,
            targetFormat = targetFormat,
            extractedText = decrypted.extractedText,
            stateSchemaJson = doc.getString("state_schema_json"),
            schemaVersion = doc.getLong("schema_version")?.toInt(),
            schemaHash = doc.getString("schema_hash"),
            updatedAt = updatedAt,
            deleted = doc.getBoolean("deleted") ?: false,
            pendingSync = 0,
        )
    }

    private fun decryptFields(
        ctx: FirestoreSyncContext,
        doc: DocumentSnapshot,
    ): DecryptedDocumentFields? {
        val title = doc.getDecryptedFirestoreField(ctx, "title").valueOrNull() ?: return null
        val json = doc.getDecryptedFirestoreField(ctx, "json")
        val author = doc.getDecryptedFirestoreField(ctx, "author")
        val remoteUrl = doc.getDecryptedFirestoreField(ctx, "remote_url")
        val remotePreview = doc.getDecryptedFirestoreField(ctx, "remote_preview_url")
        val extracted = doc.getDecryptedFirestoreField(ctx, "extracted_text")
        val anyFailed = listOf(json, author, remoteUrl, remotePreview, extracted).any { it is DecryptedFirestoreField.Failed }
        return if (anyFailed) {
            null
        } else {
            DecryptedDocumentFields(
                title = title,
                json = json.valueOrNull(),
                author = author.valueOrNull(),
                remoteUrl = remoteUrl.valueOrNull(),
                remotePreviewUrl = remotePreview.valueOrNull(),
                extractedText = extracted.valueOrNull(),
            )
        }
    }

    private fun parseTargetFormat(doc: DocumentSnapshot): MimeType? =
        doc.getString("target_format")?.let {
            runCatching { MimeType.valueOf(it) }.getOrNull()
        }

    private fun DecryptedFirestoreField.valueOrNull(): String? = (this as? DecryptedFirestoreField.Value)?.plaintext

    private data class DecryptedDocumentFields(
        val title: String,
        val json: String?,
        val author: String?,
        val remoteUrl: String?,
        val remotePreviewUrl: String?,
        val extractedText: String?,
    )
}
