package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query

/** Reads live steering rows. Kept off [MessageTranscriptSegmentDao] so that DAO stays within its function limit. */
@Dao
interface SteerSegmentDao {
    // ENC-1355: rowid order is submission order. @Upsert updates in place on
    // PK conflict, so rowid (and thus queue position) survives transitions
    // and verbatim edits; updated_at only breaks a rowid tie.
    @Query(
        """
        SELECT * FROM message_transcript_segment
        WHERE kind = 'USER_STEER' AND deleted = 0
        ORDER BY rowid ASC, updated_at ASC
        """,
    )
    suspend fun activeSteers(): List<MessageTranscriptSegmentEntity>
}
