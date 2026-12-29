package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.logging.NoOpLoggingPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.suspendRunCatching
import java.util.UUID

/**
 * Narrow seam for the data source to dispatch ordered sync events to the applier. Tests stub
 * this interface so the production [FirestoreSyncEventApplier] stays final.
 */
internal interface FirestoreSyncEventDispatcher {
    suspend fun apply(
        userId: String,
        event: FirestoreSyncEvent,
    ): FirestoreSyncEventApplier.ApplyResult
}

/**
 * Applies a single ordered sync event into the local source of truth.
 *
 * Algorithm per upsert event:
 * 1. Ignore events whose sequence is <= the persisted `lastAppliedSequence`.
 * 2. Fetch the event's source document at `entityPath`.
 * 3. Resolve required parents declared by [FirestoreSyncDependencyGraph]; if a required
 *    parent source document is missing, throw [IllegalStateException] with the exact
 *    message `"missing required parent COLLECTION/ID for COLLECTION/ID"` and do not advance
 *    the sequence.
 * 4. Upsert parents (deepest-first) and the child inside a single local-store transaction.
 * 5. Advance `lastAppliedSequence` only after the transaction commits.
 *
 * Delete events skip parent resolution and call the local-store delete path. Sequence is
 * advanced after the deletion commits.
 */
internal class FirestoreSyncEventApplier(
    private val sourceDocuments: FirestoreSyncSourceDocumentStore = ThrowingFirestoreSyncSourceDocumentStore,
    private val localStore: FirestoreSyncLocalStore = ThrowingFirestoreSyncLocalStore,
    private val stateStore: FirestoreSyncStateStore = FirestoreSyncStateStore(),
    private val loggingPort: LoggingPort = NoOpLoggingPort,
    private val telemetry: Telemetry = NoOpTelemetry,
) : FirestoreSyncEventDispatcher {
    data class ApplyResult(
        val appliedCount: Int,
        val lastAppliedSequence: Long,
    )

    override suspend fun apply(
        userId: String,
        event: FirestoreSyncEvent,
    ): ApplyResult {
        val currentSequence = stateStore.lastAppliedSequence(userId)
        if (event.sequence <= currentSequence) {
            return ApplyResult(appliedCount = 0, lastAppliedSequence = currentSequence)
        }
        val expectedSequence = currentSequence + 1
        if (event.sequence != expectedSequence) {
            throw SyncFeedSequenceGapException(
                expectedSequence = expectedSequence,
                receivedSequence = event.sequence,
            )
        }

        val applied =
            when (event.operation) {
                "delete" -> {
                    applyDelete(event)
                    true
                }
                else -> applyUpsert(userId, event)
            }

        stateStore.setLastAppliedSequence(userId, event.sequence)
        return ApplyResult(
            appliedCount = if (applied) 1 else 0,
            lastAppliedSequence = event.sequence,
        )
    }

    private suspend fun applyUpsert(
        userId: String,
        event: FirestoreSyncEvent,
    ): Boolean {
        // Resolve the dependency closure first so we fail BEFORE opening the transaction
        // when a required parent source document is missing — leaving the local store
        // and the sequence both untouched. A missing root source means this upsert was
        // superseded by a later delete/recreate race; advance past the stale pointer.
        if (event.collectionPath == "default_models") {
            val source =
                sourceDocuments.getDocument("users/$userId/${event.collectionPath}/${event.entityId}")
            if (source != null &&
                FirestoreSyncDependencyGraph.defaultModelsMissingReferencedParent(
                    userId,
                    source,
                    sourceDocuments,
                )
            ) {
                return false
            }
        }

        val resolutionOrder = mutableListOf<ResolvedDocument>()
        val seen = mutableSetOf<String>()
        val rootExists =
            resolveDocument(
                userId = userId,
                collectionPath = event.collectionPath,
                entityId = event.entityId,
                requesterPath = "${event.collectionPath}/${event.entityId}",
                resolutionOrder = resolutionOrder,
                seen = seen,
            )
        if (!rootExists) {
            return false
        }

        // resolutionOrder is parents-first because the recursion appends the requested
        // document last. Apply inside a single transaction so a constraint failure rolls
        // the whole event back. Report each skipped or decode-failed outcome once here.
        // If a required parent is skipped/undecodable, stop before applying dependent
        // children so they do not write against a stale or missing parent.
        return localStore.withTransaction {
            applyResolutionOrder(resolutionOrder, event)
        }
    }

    private suspend fun applyResolutionOrder(
        resolutionOrder: List<ResolvedDocument>,
        event: FirestoreSyncEvent,
    ): Boolean {
        for (doc in resolutionOrder) {
            val originDeviceId =
                doc.data[SYNC_DEVICE_ID_FIELD] as? String ?: event.deviceId
            val outcome =
                localStore.upsert(
                    collectionPath = doc.collectionPath,
                    entityId = doc.entityId,
                    data = doc.data,
                    eventDeviceId = originDeviceId,
                )
            loggingPort.reportUpsertOutcome(
                collectionPath = doc.collectionPath,
                entityId = doc.entityId,
                phase = "event apply",
                outcome = outcome,
                telemetry = telemetry,
            )
            // Advances the sequence past a poison parent; reconciliation recovers
            // dependent children if the parent failure was transient.
            if (outcome !is UpsertLocalOutcome.Applied) {
                return false
            }
        }
        return true
    }

    private suspend fun applyDelete(event: FirestoreSyncEvent) {
        localStore.withTransaction {
            localStore.delete(event.collectionPath, event.entityId)
        }
    }

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    private suspend fun resolveDocument(
        userId: String,
        collectionPath: String,
        entityId: String,
        requesterPath: String,
        resolutionOrder: MutableList<ResolvedDocument>,
        seen: MutableSet<String>,
    ): Boolean {
        val key = "$collectionPath/$entityId"
        if (!seen.add(key)) return true
        val path = "users/$userId/$collectionPath/$entityId"
        val source =
            sourceDocuments.getDocument(path)
                ?: if (requesterPath == key) {
                    return false
                } else {
                    throw IllegalStateException("missing required parent $key for $requesterPath")
                }
        // Resolve parents recursively before queuing this document.
        val parents = FirestoreSyncDependencyGraph.requiredParents(collectionPath, source)
        for (parent in parents) {
            resolveDocument(
                userId = userId,
                collectionPath = parent.collectionPath,
                entityId = parent.entityId,
                requesterPath = key,
                resolutionOrder = resolutionOrder,
                seen = seen,
            )
        }
        resolutionOrder.add(ResolvedDocument(collectionPath, entityId, source))
        return true
    }

    private data class ResolvedDocument(
        val collectionPath: String,
        val entityId: String,
        val data: Map<String, Any?>,
    )
}

internal interface FirestoreSyncSourceDocumentStore {
    suspend fun getDocument(path: String): Map<String, Any?>?
}

private const val SYNC_DEVICE_ID_FIELD = "_sync_device_id"
internal const val SYNC_UPSERT_DECODE_OPERATION = "sync.upsert.decode"

/** Shared no-op [Telemetry] matching [NoOpLoggingPort] for unit-test defaults. */
internal object NoOpTelemetry : Telemetry {
    override suspend fun emit(event: TelemetryEvent) = Unit

    override suspend fun <T> trace(
        span: TraceSpan,
        block: suspend () -> T,
    ): T = block()
}

/** Single shared reporting policy for [UpsertLocalOutcome] across reconciler and event applier. */
internal suspend fun LoggingPort.reportUpsertOutcome(
    collectionPath: String,
    entityId: String,
    phase: String,
    outcome: UpsertLocalOutcome,
    telemetry: Telemetry = NoOpTelemetry,
) {
    when (outcome) {
        UpsertLocalOutcome.Applied -> Unit
        is UpsertLocalOutcome.Skipped ->
            warning(
                FirestoreSyncContext.TAG,
                "Skipping $collectionPath doc $entityId during $phase: ${outcome.reason}",
            )
        is UpsertLocalOutcome.DecodeFailed -> {
            warning(
                FirestoreSyncContext.TAG,
                "Decode failed for $collectionPath doc $entityId during $phase: ${outcome.reason}",
            )
            suspendRunCatching {
                telemetry.emit(
                    OperationOutcome(
                        eventId = TelemetryEventId(UUID.randomUUID().toString()),
                        timestampMs = System.currentTimeMillis(),
                        operationName = OperationName(SYNC_UPSERT_DECODE_OPERATION),
                        outcome = OperationOutcomeKind.FAILURE,
                        errorType = OperationErrorType.UNEXPECTED_FAILURE,
                        isTerminal = true,
                    ),
                )
            }.onFailure { emitFailure ->
                warning(
                    FirestoreSyncContext.TAG,
                    "Failed to emit sync decode outcome: ${emitFailure::class.simpleName}",
                )
            }
        }
    }
}

internal interface FirestoreSyncLocalStore {
    /**
     * Apply one remote doc locally and report the typed [UpsertLocalOutcome]:
     * the adapter's own outcome, surfaced unchanged, so every caller (the
     * entity reconciler, the event applier) counts a skipped doc the same way.
     */
    suspend fun upsert(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
        eventDeviceId: String? = null,
    ): UpsertLocalOutcome

    suspend fun delete(
        collectionPath: String,
        entityId: String,
    )

    suspend fun <T> withTransaction(block: suspend () -> T): T
}

private object ThrowingFirestoreSyncSourceDocumentStore : FirestoreSyncSourceDocumentStore {
    override suspend fun getDocument(path: String): Map<String, Any?>? =
        throw IllegalStateException("FirestoreSyncSourceDocumentStore not wired in this context")
}

private object ThrowingFirestoreSyncLocalStore : FirestoreSyncLocalStore {
    override suspend fun upsert(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
        eventDeviceId: String?,
    ): UpsertLocalOutcome = throw IllegalStateException("FirestoreSyncLocalStore not wired in this context")

    override suspend fun delete(
        collectionPath: String,
        entityId: String,
    ): Unit = throw IllegalStateException("FirestoreSyncLocalStore not wired in this context")

    override suspend fun <T> withTransaction(block: suspend () -> T): T =
        throw IllegalStateException("FirestoreSyncLocalStore not wired in this context")
}
