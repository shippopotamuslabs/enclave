package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.browntowndev.enclave.domain.util.suspendRunCatching

@Dao
@Suppress("TooManyFunctions")
interface CleanupDao {
    @Transaction
    suspend fun clearUserData() {
        clearUserContent()
        // default_models RESTRICT-deletes to local/api configs and tts/media/live_voice providers — wipe first.
        deleteAllDefaultModels()
        deleteApiCredentials()
        deleteApiModelConfigurations()
        deleteLocalModelConfigurations()
        deleteLocalModels()
        deleteUtilityModels()
        deleteTtsProviders()
        deleteLiveVoiceProviders()
        deleteMediaProviders()
    }

    /**
     * Wipes user-generated content (chats, messages, memories, studio, embeddings, web search,
     * profile corpus, telemetry) while preserving model/provider configuration. Use [clearUserData]
     * for full account wipe / sign-out.
     */
    @Transaction
    suspend fun clearUserContent() {
        deleteChats()
        deleteMessageCommittedInferencePrompts()
        deleteMessages()
        deleteMessageTranscriptSegments()
        deleteMessageInferenceTelemetry()
        deleteChatSummaries()
        deleteMessageFiles()
        deleteVisionAnalysis()
        deleteMemories()
        deleteLibraryItems()
        deleteLibraryFolders()
        deleteEmbeddings()
        suspendRunCatching {
            deleteMemoryEmbeddings(SimpleSQLiteQuery("DELETE FROM memory_embeddings"))
        }
        suspendRunCatching {
            deleteDocumentEmbeddings(SimpleSQLiteQuery("DELETE FROM document_embeddings"))
        }
        suspendRunCatching {
            deleteArtifactBlockEmbeddings(SimpleSQLiteQuery("DELETE FROM artifact_block_embeddings"))
        }
        deleteWebSearchSources()
        deleteProfileCorpusMessages()
        deleteProfileCorpusConversations()
        deleteProfileCorpusFindings()
        deleteProfileAnalysisRuns()
        deleteTelemetryEvents()
    }

    @Query("DELETE FROM chat")
    suspend fun deleteChats()

    @Query("DELETE FROM message_committed_inference_prompt")
    suspend fun deleteMessageCommittedInferencePrompts()

    @Query("DELETE FROM message")
    suspend fun deleteMessages()

    @Query("DELETE FROM message_transcript_segment")
    suspend fun deleteMessageTranscriptSegments()

    @Query("DELETE FROM message_inference_telemetry")
    suspend fun deleteMessageInferenceTelemetry()

    @Query("DELETE FROM chat_summary")
    suspend fun deleteChatSummaries()

    @Query("DELETE FROM message_file")
    suspend fun deleteMessageFiles()

    @Query("DELETE FROM message_vision_analysis")
    suspend fun deleteVisionAnalysis()

    @Query("DELETE FROM memories")
    suspend fun deleteMemories()

    @Query("DELETE FROM library_items")
    suspend fun deleteLibraryItems()

    @Query("DELETE FROM library_items WHERE segment = :segment")
    suspend fun deleteLibraryItemsBySegment(segment: String)

    @Query("DELETE FROM library_items WHERE source_kind = :sourceKind")
    suspend fun deleteLibraryItemsBySourceKind(sourceKind: String)

    @Query("DELETE FROM library_folders")
    suspend fun deleteLibraryFolders()

    @Query("DELETE FROM library_folders WHERE segment = :segment")
    suspend fun deleteLibraryFoldersBySegment(segment: String)

    @Query("DELETE FROM api_credentials")
    suspend fun deleteApiCredentials()

    @Query("DELETE FROM api_model_configurations")
    suspend fun deleteApiModelConfigurations()

    @Query("DELETE FROM default_models")
    suspend fun deleteAllDefaultModels()

    @Query("DELETE FROM local_model_configurations")
    suspend fun deleteLocalModelConfigurations()

    @Query("DELETE FROM local_models")
    suspend fun deleteLocalModels()

    @Query("DELETE FROM utility_models")
    suspend fun deleteUtilityModels()

    @Query("DELETE FROM tts_providers")
    suspend fun deleteTtsProviders()

    @Query("DELETE FROM live_voice_providers")
    suspend fun deleteLiveVoiceProviders()

    @Query("DELETE FROM media_providers")
    suspend fun deleteMediaProviders()

    @Query("DELETE FROM embeddings")
    suspend fun deleteEmbeddings()

    @RawQuery
    suspend fun deleteMemoryEmbeddings(query: SupportSQLiteQuery): Long

    @RawQuery
    suspend fun deleteDocumentEmbeddings(query: SupportSQLiteQuery): Long

    @RawQuery
    suspend fun deleteArtifactBlockEmbeddings(query: SupportSQLiteQuery): Long

    @Query("DELETE FROM web_search_source")
    suspend fun deleteWebSearchSources()

    @Query("DELETE FROM profile_corpus_messages")
    suspend fun deleteProfileCorpusMessages()

    @Query("DELETE FROM profile_corpus_conversations")
    suspend fun deleteProfileCorpusConversations()

    @Query("DELETE FROM profile_corpus_findings")
    suspend fun deleteProfileCorpusFindings()

    @Query("DELETE FROM profile_analysis_runs")
    suspend fun deleteProfileAnalysisRuns()

    @Query("DELETE FROM telemetry_events")
    suspend fun deleteTelemetryEvents()
}
