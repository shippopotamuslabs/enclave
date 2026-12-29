package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

internal class FirestoreCloudPurgeClient(
    private val ctx: FirestoreSyncContext,
    private val listenerCoordinator: FirestoreListenerCoordinator,
    private val syncMutex: Mutex,
    private val deleteAccountCallable: suspend () -> Unit,
) {
    suspend fun deleteUserAccount(): Result<Unit> =
        syncMutex.withLock {
            runCatching {
                ctx.userIdProvider() ?: error("Not signed in")
                deleteAccountCallable()
                listenerCoordinator.detachAllListeners()
            }
        }

    suspend fun deleteAllChatsFromCloud(cutoffMillis: Long): Result<Unit> =
        withCloudPurge {
            val userId = ctx.userIdProvider() ?: return@withCloudPurge Result.failure(IllegalStateException("Not signed in"))
            val collections =
                listOf(
                    "chats",
                    "messages",
                    "documents",
                    "library_item_states",
                    "chat_summaries",
                    "message_transcript_segments",
                    "message_inference_telemetry",
                    "vision_analysis",
                    "message_files",
                    "web_search_sources",
                )
            for (collection in collections) {
                if (collection == "documents") {
                    deleteDocumentsUpToCutoff(
                        parentPath = "users/$userId",
                        segment = collection,
                        cutoffMillis = cutoffMillis,
                        predicate = { doc -> doc.isDocgenOrChatBound() },
                    )
                } else {
                    deleteDocumentsUpToCutoff(parentPath = "users/$userId", segment = collection, cutoffMillis = cutoffMillis)
                }
            }
            Result.success(Unit)
        }

    suspend fun deleteAllMediaFromCloud(cutoffMillis: Long): Result<Unit> =
        withCloudPurge {
            val userId = ctx.userIdProvider() ?: return@withCloudPurge Result.failure(IllegalStateException("Not signed in"))
            deleteDocumentsUpToCutoff(parentPath = "users/$userId", segment = "studio_gallery", cutoffMillis = cutoffMillis)
            deleteDocumentsUpToCutoff(
                parentPath = "users/$userId",
                segment = "studio_albums",
                cutoffMillis = cutoffMillis,
                predicate = { doc -> doc.isMediaFolder() },
            )
            Result.success(Unit)
        }

    suspend fun deleteAllMemoriesFromCloud(cutoffMillis: Long): Result<Unit> =
        withCloudPurge {
            val userId = ctx.userIdProvider() ?: return@withCloudPurge Result.failure(IllegalStateException("Not signed in"))
            deleteDocumentsUpToCutoff(parentPath = "users/$userId", segment = "memories", cutoffMillis = cutoffMillis)
            Result.success(Unit)
        }

    suspend fun deleteAllArtifactsFromCloud(cutoffMillis: Long): Result<Unit> =
        withCloudPurge {
            val userId = ctx.userIdProvider() ?: return@withCloudPurge Result.failure(IllegalStateException("Not signed in"))
            deleteDocumentsUpToCutoff(
                parentPath = "users/$userId",
                segment = "documents",
                cutoffMillis = cutoffMillis,
                predicate = { doc -> doc.isDocgenDocument() },
            )
            Result.success(Unit)
        }

    private suspend fun <T> withCloudPurge(block: suspend () -> Result<T>): Result<T> =
        syncMutex.withLock {
            ctx.purgeInProgress.set(true)
            try {
                block()
            } catch (failure: Exception) {
                Result.failure(failure)
            } finally {
                ctx.purgeInProgress.set(false)
                ctx.cleanupOrphanedPlaceholderChats()
            }
        }

    // Deletes only documents whose updated_at is at or before the confirmation
    // cutoff (ENC-632). Documents without a readable updated_at are preserved:
    // absence of evidence is never treated as in-scope. Pagination advances a
    // startAfter cursor regardless of eligibility, so preserved documents
    // cannot stall the sweep, and retries reuse the same cutoff.
    private suspend fun deleteDocumentsUpToCutoff(
        parentPath: String,
        segment: String,
        cutoffMillis: Long,
        predicate: (DocumentSnapshot) -> Boolean = { true },
    ) {
        var query: Query =
            ctx.firestore
                .collection("$parentPath/$segment")
                .limit(FirestoreSyncContext.FIRESTORE_DELETE_PAGE_SIZE)
        var snapshot = query.get(Source.SERVER).await()
        while (snapshot.documents.isNotEmpty()) {
            val documents = snapshot.documents
            val eligible =
                documents.filter { document ->
                    val updatedAt = runCatching { document.getLong("updated_at") }.getOrNull()
                    updatedAt != null && updatedAt <= cutoffMillis && predicate(document)
                }
            if (eligible.isNotEmpty()) {
                val batch = ctx.firestore.batch()
                eligible.forEach { document -> batch.delete(document.reference) }
                batch.commit().await()
            }
            if (documents.size < FirestoreSyncContext.FIRESTORE_DELETE_PAGE_SIZE) break
            query = query.startAfter(documents.last())
            snapshot = query.get(Source.SERVER).await()
        }
    }
}

private fun DocumentSnapshot.isMediaFolder(): Boolean {
    val seg = getString("segment")
    return seg == null || seg == LibrarySegment.MEDIA.name
}

private fun DocumentSnapshot.isDocgenDocument(): Boolean {
    val kind = getString("source_kind")
    return kind == null || kind == LibrarySourceKind.DOCGEN.name
}

private fun DocumentSnapshot.isDocgenOrChatBound(): Boolean = isDocgenDocument() || !getString("chat_id").isNullOrBlank()
