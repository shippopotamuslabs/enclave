package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery

@Dao
interface ArtifactBlockEmbeddingDao {
    @RawQuery
    suspend fun deleteBlockEmbedding(query: SupportSQLiteQuery): Int

    @RawQuery
    suspend fun insertBlockEmbedding(query: SupportSQLiteQuery): Long

    @RawQuery
    suspend fun searchSimilarBlocks(query: SupportSQLiteQuery): List<String>
}
