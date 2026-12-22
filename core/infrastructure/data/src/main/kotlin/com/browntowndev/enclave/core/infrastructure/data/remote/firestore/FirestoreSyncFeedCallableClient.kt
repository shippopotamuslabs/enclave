package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.sync.isPermissionDenied
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

internal data class BackfillSyncFeedResult(
    val status: String,
    val eventsWritten: Int,
    val nextSequence: Long,
)

internal open class FirestoreSyncFeedCallableClient(
    private val loggingPort: LoggingPort,
    private val call: suspend (String, Map<String, Any>) -> Any?,
) {
    constructor(functions: FirebaseFunctions, loggingPort: LoggingPort) : this(
        loggingPort,
        { name, data ->
            try {
                functions
                    .getHttpsCallable(name)
                    .call(data)
                    .await()
                    .data
            } catch (failure: Throwable) {
                if (failure.isPermissionDenied()) throw PermissionDenied(failure)
                throw failure
            }
        },
    )

    internal class PermissionDenied(
        cause: Throwable,
    ) : RuntimeException(cause)

    @Volatile
    private var permissionDeniedStopped = false

    open suspend fun backfillIfNeeded(userId: String): BackfillSyncFeedResult? {
        if (permissionDeniedStopped) return null
        return invokeBackfillCallable(userId)
    }

    /**
     * Marks an account whose feed already has trigger-written events as initialized without
     * re-scanning every entity collection (migration path for pre-backfill accounts).
     */
    open suspend fun markFeedInitializedIfNeeded(userId: String): BackfillSyncFeedResult? {
        if (permissionDeniedStopped) return null
        return invokeBackfillCallable(userId, mapOf("migrationOnly" to true))
    }

    private suspend fun invokeBackfillCallable(
        userId: String,
        data: Map<String, Any> = emptyMap(),
    ): BackfillSyncFeedResult? =
        suspendRunCatching {
            val payload = call(BACKFILL_CALLABLE, data) as? Map<*, *> ?: return@suspendRunCatching null
            BackfillSyncFeedResult(
                status = payload["status"] as? String ?: "unknown",
                eventsWritten = (payload["eventsWritten"] as? Number)?.toInt() ?: 0,
                nextSequence = (payload["nextSequence"] as? Number)?.toLong() ?: 0L,
            )
        }.onFailure { failure ->
            if (failure is PermissionDenied) {
                if (!permissionDeniedStopped) {
                    permissionDeniedStopped = true
                    loggingPort.warning(
                        FirestoreSyncContext.TAG,
                        "backfillSyncFeed callable denied (subscription required); stopping further calls",
                    )
                }
            } else {
                loggingPort.error(
                    FirestoreSyncContext.TAG,
                    "backfillSyncFeed callable failed for uid=$userId",
                    failure,
                )
            }
        }.getOrNull()

    companion object {
        const val BACKFILL_CALLABLE = "backfillSyncFeedCallable"
    }
}
