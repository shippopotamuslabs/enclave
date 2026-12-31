package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao

class FakeCleanupDao : CleanupDao {
    /** Names of the delete methods invoked, in order. */
    val calls = mutableListOf<String>()

    private fun record(name: String) {
        calls += name
    }

    override suspend fun deleteChats() = record("deleteChats")

    override suspend fun deleteMessageCommittedInferencePrompts() = record("deleteMessageCommittedInferencePrompts")

    override suspend fun deleteMessages() = record("deleteMessages")

    override suspend fun deleteMessageTranscriptSegments() = record("deleteMessageTranscriptSegments")

    override suspend fun deleteMessageInferenceTelemetry() = record("deleteMessageInferenceTelemetry")

    override suspend fun deleteChatSummaries() = record("deleteChatSummaries")

    override suspend fun deleteMessageFiles() = record("deleteMessageFiles")

    override suspend fun deleteLibraryItems() = record("deleteLibraryItems")

    override suspend fun deleteLibraryItemsBySegment(segment: String) = record("deleteLibraryItemsBySegment($segment)")

    override suspend fun deleteLibraryItemsBySourceKind(sourceKind: String) = record("deleteLibraryItemsBySourceKind($sourceKind)")

    override suspend fun deleteLibraryFolders() = record("deleteLibraryFolders")

    override suspend fun deleteLibraryFoldersBySegment(segment: String) = record("deleteLibraryFoldersBySegment($segment)")

    override suspend fun deleteVisionAnalysis() = record("deleteVisionAnalysis")

    override suspend fun deleteMemories() = record("deleteMemories")

    override suspend fun deleteApiCredentials() = record("deleteApiCredentials")

    override suspend fun deleteApiModelConfigurations() = record("deleteApiModelConfigurations")

    override suspend fun deleteAllDefaultModels() = record("deleteAllDefaultModels")

    override suspend fun deleteLocalModelConfigurations() = record("deleteLocalModelConfigurations")

    override suspend fun deleteLocalModels() = record("deleteLocalModels")

    override suspend fun deleteUtilityModels() = record("deleteUtilityModels")

    override suspend fun deleteTtsProviders() = record("deleteTtsProviders")

    override suspend fun deleteLiveVoiceProviders() = record("deleteLiveVoiceProviders")

    override suspend fun deleteMediaProviders() = record("deleteMediaProviders")

    override suspend fun deleteEmbeddings() = record("deleteEmbeddings")

    override suspend fun deleteMemoryEmbeddings(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        record("deleteMemoryEmbeddings")
        return 0L
    }

    override suspend fun deleteDocumentEmbeddings(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        record("deleteDocumentEmbeddings")
        return 0L
    }

    override suspend fun deleteArtifactBlockEmbeddings(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        record("deleteArtifactBlockEmbeddings")
        return 0L
    }

    override suspend fun deleteWebSearchSources() = record("deleteWebSearchSources")

    override suspend fun deleteProfileCorpusMessages() = record("deleteProfileCorpusMessages")

    override suspend fun deleteProfileCorpusConversations() = record("deleteProfileCorpusConversations")

    override suspend fun deleteProfileCorpusFindings() = record("deleteProfileCorpusFindings")

    override suspend fun deleteProfileAnalysisRuns() = record("deleteProfileAnalysisRuns")

    override suspend fun deleteTelemetryEvents() = record("deleteTelemetryEvents")
}
