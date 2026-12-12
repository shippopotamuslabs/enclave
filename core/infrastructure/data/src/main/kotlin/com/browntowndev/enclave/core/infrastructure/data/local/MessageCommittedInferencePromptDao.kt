package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.browntowndev.enclave.domain.model.chat.MessageId

@Dao
interface MessageCommittedInferencePromptDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(entity: MessageCommittedInferencePromptEntity)

    @Query("SELECT * FROM message_committed_inference_prompt WHERE message_id = :messageId")
    suspend fun getByMessageId(messageId: MessageId): MessageCommittedInferencePromptEntity?

    @Query("SELECT * FROM message_committed_inference_prompt WHERE message_id IN (:messageIds)")
    suspend fun getByMessageIds(messageIds: List<MessageId>): List<MessageCommittedInferencePromptEntity>

    @Query("DELETE FROM message_committed_inference_prompt WHERE message_id = :messageId")
    suspend fun deleteByMessageId(messageId: MessageId)
}
