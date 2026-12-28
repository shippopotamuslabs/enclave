package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId

@Entity(
    tableName = "library_items",
    foreignKeys = [
        ForeignKey(
            entity = LibraryFolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("folder_id"),
        Index("segment"),
        Index("message_id"),
        Index("chat_id"),
        Index(value = ["session_id", "content_hash"]),
    ],
)
data class LibraryItemEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long = 0L,
    @ColumnInfo(name = "content_hash")
    val contentHash: String? = null,
    val segment: String,
    @ColumnInfo(name = "folder_id")
    val folderId: String? = null,
    @ColumnInfo(name = "pinned_in_library")
    val pinnedInLibrary: Boolean = false,
    @ColumnInfo(name = "pinned_to_history")
    val pinnedToHistory: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "modified_at")
    val modifiedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "last_opened_at")
    val lastOpenedAt: Long? = null,
    @ColumnInfo(name = "source_kind")
    val sourceKind: String,
    @ColumnInfo(name = "chat_id")
    val chatId: ChatId? = null,
    @ColumnInfo(name = "message_id")
    val messageId: MessageId? = null,
    @ColumnInfo(name = "session_id")
    val sessionId: String? = null,
    @ColumnInfo(name = "sync_status")
    val syncStatus: String = "LOCAL_ONLY",
    @ColumnInfo(name = "local_uri")
    val localUri: String = "",
    @ColumnInfo(name = "preview_uri")
    val previewUri: String? = null,
    @ColumnInfo(name = "remote_url")
    val remoteUrl: String? = null,
    @ColumnInfo(name = "remote_preview_url")
    val remotePreviewUrl: String? = null,
    @ColumnInfo(name = "staging_remote_url")
    val stagingRemoteUrl: String? = null,
    @ColumnInfo(name = "is_interactive_html")
    val isInteractiveHtml: Boolean = false,
    val prompt: String? = null,
    @ColumnInfo(name = "media_type")
    val mediaType: String? = null,
    @ColumnInfo(name = "document_json")
    val documentJson: String? = null,
    val author: String? = null,
    @ColumnInfo(name = "target_format")
    val targetFormat: MimeType? = null,
    @ColumnInfo(name = "extracted_text")
    val extractedText: String? = null,
    @ColumnInfo(name = "state_schema_json")
    val stateSchemaJson: String? = null,
    @ColumnInfo(name = "schema_version")
    val schemaVersion: Int? = null,
    @ColumnInfo(name = "schema_hash")
    val schemaHash: String? = null,
    @ColumnInfo(name = "pending_sync")
    val pendingSync: Int = 0,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
)
