package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query

/** Reads live steering rows. Kept off [MessageTranscriptSegmentDao] so that DAO stays within its function limit. */
@Dao
interface SteerSegmentDao {
    @Query(
        """
        SELECT * FROM message_transcript_segment
        WHERE kind = 'USER_STEER' AND deleted = 0
        """,
    )
    suspend fun activeSteers(): List<MessageTranscriptSegmentEntity>
}
