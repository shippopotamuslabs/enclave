package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId

@Dao
interface LibraryItemMutationDao {
    @Query("UPDATE library_items SET folder_id = :folderId, pending_sync = 1, updated_at = :timestamp WHERE id IN (:itemIds)")
    suspend fun updateFolderForItems(
        itemIds: List<String>,
        folderId: String?,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE library_items SET folder_id = NULL, pending_sync = 1, updated_at = :timestamp WHERE folder_id = :folderId")
    suspend fun clearFolderForItems(
        folderId: String,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query(
        """
        UPDATE library_items
        SET pinned_in_library = CASE WHEN :pinTarget = 'LIBRARY' THEN :pinned ELSE pinned_in_library END,
            pinned_to_history = CASE WHEN :pinTarget = 'HISTORY' THEN :pinned ELSE pinned_to_history END,
            pending_sync = 1,
            updated_at = :timestamp
        WHERE id = :itemId
        """,
    )
    suspend fun setPinned(
        itemId: String,
        pinTarget: String,
        pinned: Boolean,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE library_items SET last_opened_at = :openedAt WHERE id = :itemId")
    suspend fun updateLastOpenedAt(
        itemId: String,
        openedAt: Long,
    )

    @Query(
        """
        UPDATE library_items
        SET target_format = :targetFormat,
            mime_type = :mimeType,
            modified_at = :timestamp,
            pending_sync = 1,
            updated_at = :timestamp
        WHERE id = :itemId
        """,
    )
    suspend fun updateTargetFormat(
        itemId: String,
        targetFormat: MimeType,
        mimeType: String,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE library_items SET deleted = 1, pending_sync = 1, updated_at = :timestamp WHERE id IN (:itemIds)")
    suspend fun softDeleteByIds(
        itemIds: List<String>,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query(
        """
        UPDATE library_items
        SET deleted = 1, pending_sync = 1, updated_at = :timestamp
        WHERE message_id = :messageId AND source_kind = 'DOCGEN' AND deleted = 0
        """,
    )
    suspend fun softDeleteDocgenByMessageId(
        messageId: MessageId,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query(
        """
        UPDATE library_items
        SET deleted = 1, pending_sync = 1, updated_at = :timestamp
        WHERE source_kind = 'DOCGEN'
          AND deleted = 0
          AND (
              chat_id = :chatId
              OR message_id IN (SELECT id FROM message WHERE chat_id = :chatId)
          )
        """,
    )
    suspend fun softDeleteDocgenByChatId(
        chatId: ChatId,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query(
        """
        UPDATE library_items
        SET deleted = 1, pending_sync = 1, updated_at = :timestamp
        WHERE source_kind = :sourceKind AND deleted = 0
        """,
    )
    suspend fun softDeleteAllBySourceKind(
        sourceKind: String,
        timestamp: Long = System.currentTimeMillis(),
    )

    @Query("DELETE FROM library_items WHERE id IN (:ids) AND deleted = 1")
    suspend fun purgeDeleted(ids: List<String>)
}
