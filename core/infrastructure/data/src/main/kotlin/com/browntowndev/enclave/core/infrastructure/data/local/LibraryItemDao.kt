package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryItemDao {
    @Query("SELECT * FROM library_items WHERE (:segment IS NULL OR segment = :segment) AND deleted = 0 ORDER BY created_at DESC")
    fun observeItems(segment: String? = null): Flow<List<LibraryItemEntity>>

    @Query(
        """
        SELECT * FROM library_items
        WHERE segment = :segment
          AND ((:folderId IS NULL AND folder_id IS NULL) OR folder_id = :folderId)
          AND deleted = 0
        ORDER BY created_at DESC
        """,
    )
    fun observeItemsInFolder(
        segment: String,
        folderId: String?,
    ): Flow<List<LibraryItemEntity>>

    // Chat documents for the card read model (ENC-1093): DOCGEN and CAC
    // deliverables anchored by provenance. CAC joins DOCGEN here so CAC
    // cards and attached documents render in chat; STUDIO_MEDIA stays out.
    @Query(
        """
        SELECT * FROM library_items
        WHERE source_kind IN ('DOCGEN', 'CAC') AND deleted = 0
          AND (
              chat_id = :chatId
              OR message_id IN (SELECT id FROM message WHERE chat_id = :chatId AND deleted = 0)
          )
        ORDER BY created_at ASC
        """,
    )
    fun observeDocgenItemsByChatId(chatId: ChatId): Flow<List<LibraryItemEntity>>

    @Query(
        """
        SELECT * FROM library_items
        WHERE message_id = :messageId AND source_kind = 'DOCGEN' AND deleted = 0
        ORDER BY created_at ASC
        """,
    )
    fun observeDocgenItemsByMessageId(messageId: MessageId): Flow<List<LibraryItemEntity>>

    @Query("SELECT * FROM library_items WHERE id = :id AND deleted = 0")
    suspend fun getItemById(id: String): LibraryItemEntity?

    @Query(
        """
        SELECT * FROM library_items
        WHERE session_id = :sessionId AND content_hash = :contentHash AND deleted = 0
        LIMIT 1
        """,
    )
    suspend fun findBySessionAndContentHash(
        sessionId: String,
        contentHash: String,
    ): LibraryItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItem(item: LibraryItemEntity)

    @Update
    suspend fun updateItem(item: LibraryItemEntity)

    @Query("SELECT id FROM library_items WHERE segment = :segment AND deleted = 0")
    suspend fun getAllActiveIdsBySegment(segment: String): List<String>

    @Query("SELECT id FROM library_items WHERE segment = :segment AND source_kind = :sourceKind AND deleted = 0")
    suspend fun getAllActiveIdsBySegmentAndSource(
        segment: String,
        sourceKind: String,
    ): List<String>
}
