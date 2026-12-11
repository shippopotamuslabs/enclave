package com.browntowndev.enclave.core.infrastructure.inference.appendonly

import com.browntowndev.enclave.domain.model.inference.appendonly.AppendOnlyMessage
import com.browntowndev.enclave.domain.model.inference.appendonly.AppendOnlyMessageDigest
import com.browntowndev.enclave.domain.model.inference.appendonly.AppendOnlyMessageLog
import com.browntowndev.enclave.domain.model.inference.appendonly.AppendOnlyInvalidationPolicy
import com.browntowndev.enclave.domain.model.inference.appendonly.FrozenSidecarSnapshot
import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.domain.model.inference.appendonly.SidecarMarkerFactory
import com.browntowndev.enclave.domain.model.inference.appendonly.StablePrefixSnapshot
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar

/**
 * Session-scoped append-only provider context (Pi invariant).
 */
internal class ProviderAppendOnlyContext(
    private val onLogCleared: ((reason: String) -> Unit)? = null,
) {
    private var stablePrefix: StablePrefixSnapshot? = null
    private val log = AppendOnlyMessageLog()
    private val frozenSidecarSnapshots = mutableListOf<FrozenSidecarSnapshot>()
    private var lastSyncCount = 0
    private var syncedDigest: UInt = 0u
    private var pendingTurnBoundaryReanchor = false
    private var lastShippedSidecarText: String? = null
    private var lastSeenRevision: Long? = null
    private var pendingLiveMarkerId: String? = null
    var clearCount: Int = 0
        private set

    /** Reason for the most recent [clearLogState] (excluding [invalidate]). */
    var lastClearReason: String? = null
        private set

    fun ensureStablePrefix(
        systemPrompt: String,
        toolsFingerprint: String,
    ): StablePrefixSnapshot {
        val current = stablePrefix
        if (
            current != null &&
            AppendOnlyInvalidationPolicy.shouldReuseStablePrefix(
                existing = current,
                systemPrompt = systemPrompt,
                toolsFingerprint = toolsFingerprint,
            )
        ) {
            return current
        }
        val nextVersion = AppendOnlyInvalidationPolicy.nextStablePrefixVersion(current)
        val snapshot =
            StablePrefixSnapshot(
                systemPrompt = systemPrompt,
                toolsFingerprint = toolsFingerprint,
                version = nextVersion,
            )
        stablePrefix = snapshot
        return snapshot
    }

    /**
     * Re-anchor digest cursor at a user-turn boundary without clearing frozen sidecars or the log.
     * The next [syncMessages] skips prefix [digest_mismatch] detection (committed rehydrate drift).
     */
    fun markTurnBoundaryForReanchor() {
        pendingTurnBoundaryReanchor = true
    }

    fun syncMessages(
        normalized: List<AppendOnlyMessage>,
        transcriptRevision: Long? = null,
    ) {
        // Proactively clear on Rust compaction boundary before comparing digests.
        // The async CompactionBoundaryApplied event may not have been processed yet
        // when completeSingleTurn delivers the compacted messages, so we detect
        // the revision bump here to avoid a false-positive digest_mismatch that
        // would wipe all frozen sidecars and destroy the prompt-cache prefix.
        if (transcriptRevision != null) {
            if (
                AppendOnlyInvalidationPolicy.shouldClearOnRevisionAdvance(
                    lastSeenRevision = lastSeenRevision,
                    transcriptRevision = transcriptRevision,
                )
            ) {
                clearLogState(reason = "rust_compaction_boundary")
            }
            lastSeenRevision = transcriptRevision
        }
        val skipDigestMismatchOnReanchor = pendingTurnBoundaryReanchor
        if (pendingTurnBoundaryReanchor) {
            pendingTurnBoundaryReanchor = false
        }
        if (shouldClearOnDigestMismatch(skipDigestMismatchOnReanchor, normalized)) {
            clearLogState(reason = "digest_mismatch")
        }
        if (
            AppendOnlyInvalidationPolicy.shouldClearOnShorterArray(
                normalizedSize = normalized.size,
                lastSyncCount = lastSyncCount,
            )
        ) {
            clearLogState(reason = "compaction_shorter_array")
        }
        val newMessages = normalized.drop(lastSyncCount)
        log.extend(newMessages)
        lastSyncCount = normalized.size
        syncedDigest = AppendOnlyMessageDigest.compute(normalized)
    }

    fun committedMessageCount(): Int = log.size

    fun committedVolatileSidecarTexts(): List<String> = frozenSidecarSnapshots.map { it.text }

    fun frozenSidecarsForWireReplay(): List<FrozenSidecarSnapshot> = frozenSidecarSnapshots.toList()

    fun resolveContextSidecarsForWire(built: String?): ResolvedSidecar? {
        val trimmed = built?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed == lastShippedSidecarText) {
            pendingLiveMarkerId = null
            return null
        }
        lastShippedSidecarText = trimmed
        val marker = SidecarMarkerFactory.newMarker(trimmed)
        pendingLiveMarkerId = marker.markerId
        return ResolvedSidecar(text = trimmed, markerId = marker.markerId)
    }

    fun hasFrozenPreRetrievalSidecar(): Boolean = frozenSidecarSnapshots.any { PreRetrievalContextSidecar.isSidecarText(it.text) }

    fun clearOnRustCompactionBoundary(revisionAfter: Long? = null) {
        if (revisionAfter != null) lastSeenRevision = revisionAfter
        clearLogState(reason = "rust_compaction_boundary")
    }

    fun appendVolatileSidecar(
        sidecarText: String,
        markerId: String,
        delivery: VolatileContextDelivery,
    ) {
        if (sidecarText.isBlank()) return
        val mappedInsertIndex =
            when (delivery) {
                is VolatileContextDelivery.OpenAiTailBeforeLastSessionMessage ->
                    delivery.sessionLastIndex.coerceAtLeast(0)
                else -> 0
            }
        frozenSidecarSnapshots.add(
            FrozenSidecarSnapshot(
                text = sidecarText,
                markerId = markerId,
                mappedInsertIndex = mappedInsertIndex,
            ),
        )
    }

    fun endTurnFreezeSidecar(
        sidecarText: String,
        markerId: String,
        mappedInsertIndex: Int,
    ) {
        if (sidecarText.isBlank()) return
        val resolvedMarkerId =
            markerId.takeIf { it.isNotBlank() }
                ?: pendingLiveMarkerId
                ?: SidecarMarkerFactory.newMarker(sidecarText).markerId
        pendingLiveMarkerId = null
        frozenSidecarSnapshots.add(
            FrozenSidecarSnapshot(
                text = sidecarText,
                markerId = resolvedMarkerId,
                mappedInsertIndex = mappedInsertIndex,
            ),
        )
        lastShippedSidecarText = sidecarText.trim()
    }

    fun logMessages(): List<AppendOnlyMessage> = log.toMessages()

    fun invalidate() {
        stablePrefix = null
        clearLogState(reason = "session_invalidate")
        frozenSidecarSnapshots.clear()
        lastSeenRevision = null
    }

    private fun shouldClearOnDigestMismatch(
        skipDigestMismatchOnReanchor: Boolean,
        normalized: List<AppendOnlyMessage>,
    ): Boolean =
        AppendOnlyInvalidationPolicy.shouldClearOnDigestMismatch(
            skipOnReanchor = skipDigestMismatchOnReanchor,
            lastSyncCount = lastSyncCount,
            normalizedSize = normalized.size,
            syncedDigest = syncedDigest,
            prefixDigest = { AppendOnlyMessageDigest.compute(normalized.take(lastSyncCount)) },
        )

    private fun clearLogState(reason: String) {
        val hadCommitted = log.size > 0 || lastSyncCount > 0
        log.clear()
        frozenSidecarSnapshots.clear()
        lastShippedSidecarText = null
        pendingLiveMarkerId = null
        lastSyncCount = 0
        syncedDigest = 0u
        clearCount += 1
        if (reason != "session_invalidate") {
            lastClearReason = reason
        }
        if (hadCommitted && reason != "session_invalidate") {
            onLogCleared?.invoke(reason)
        }
    }
}
