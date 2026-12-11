package com.browntowndev.enclave.domain.model.inference.appendonly

/**
 * Provider-neutral invalidation policy for append-only prompt-cache sync.
 *
 * The rules encoded here are the domain invariants of the append-only
 * context (see the Pi invariant): the stable prefix (system prompt + tools
 * fingerprint) is never mutated in place, a committed message prefix is
 * never silently rewritten, and Rust-side compaction invalidates the
 * committed log before digest comparison can misread it as drift.
 * Session mechanics that apply these decisions live with the provider
 * adapters; every decision of *whether* to clear/reuse/create is made here
 * so the policy is testable without any provider or wire code.
 */
object AppendOnlyInvalidationPolicy {
    /**
     * The stable prefix may be reused only when both halves are unchanged.
     * Reuse is what keeps the provider prompt-cache prefix byte-identical
     * across turns.
     */
    fun shouldReuseStablePrefix(
        existing: StablePrefixSnapshot?,
        systemPrompt: String,
        toolsFingerprint: String,
    ): Boolean =
        existing != null &&
            existing.systemPrompt == systemPrompt &&
            existing.toolsFingerprint == toolsFingerprint

    /** Next stable-prefix version after [existing] (first snapshot is version 1). */
    fun nextStablePrefixVersion(existing: StablePrefixSnapshot?): Int = (existing?.version ?: 0) + 1

    /**
     * A transcript revision increase means the Rust engine compacted the
     * transcript; the committed log must clear proactively, before digest
     * comparison, so compaction is not misread as a digest mismatch that
     * wipes frozen sidecars and the prompt-cache prefix.
     */
    fun shouldClearOnRevisionAdvance(
        lastSeenRevision: Long?,
        transcriptRevision: Long?,
    ): Boolean = lastSeenRevision != null && transcriptRevision != null && transcriptRevision > lastSeenRevision

    /**
     * Clear when the committed prefix no longer matches the incoming
     * messages. Skipped on a turn-boundary reanchor (committed rehydrate
     * drift is expected there), when nothing is committed yet, and when the
     * incoming array is shorter than the committed count (that case is the
     * shorter-array rule below, not a prefix rewrite).
     */
    fun shouldClearOnDigestMismatch(
        skipOnReanchor: Boolean,
        lastSyncCount: Int,
        normalizedSize: Int,
        syncedDigest: UInt,
        prefixDigest: () -> UInt,
    ): Boolean {
        if (skipOnReanchor || lastSyncCount <= 0) return false
        if (lastSyncCount > normalizedSize) return false
        return prefixDigest() != syncedDigest
    }

    /**
     * Clear when the incoming array shrank below the committed count:
     * compaction replaced the tail with fewer messages.
     */
    fun shouldClearOnShorterArray(
        normalizedSize: Int,
        lastSyncCount: Int,
    ): Boolean = normalizedSize < lastSyncCount
}
