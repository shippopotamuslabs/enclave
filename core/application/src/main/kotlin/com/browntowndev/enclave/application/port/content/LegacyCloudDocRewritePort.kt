package com.browntowndev.enclave.application.port.content

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/** Bounded operation name recorded for one legacy rewrite pass (ENC-1389). */
const val LEGACY_REWRITE_OPERATION: String = "cloud.sync.legacy_rewrite"

/** Bounded operation name recorded for one per-doc legacy rewrite failure (ENC-1389). */
const val LEGACY_REWRITE_DOC_OPERATION: String = "cloud.sync.legacy_rewrite_doc"

/**
 * Startup legacy-doc rewrite seam (ENC-1389): converts Firestore docs that
 * still carry legacy device-key sensitive fields to the ENC-1387
 * server-envelope form in place. Implementations page the catalog
 * collections under `users/{uid}/`, decrypt each legacy value locally with
 * the device key, re-encrypt through the same outbound builder the sync
 * path uses, and merge-set the v2 doc (marker + per-field hashes + deletes
 * for stale v1 snake keys). Idempotent: converted docs carry the v2
 * marker and are skipped on reruns; a crash between the server encrypt
 * and the doc update simply re-runs and overwrites. Per-doc failures and
 * per-collection scan failures are contained (the doc stays legacy and
 * retries next startup; a failed scan contributes zero rewritten docs for
 * that collection and later collections still run) and reported through
 * bounded telemetry by the implementation; they are returned in
 * [LegacyDocRewriteOutcome] and never throw. Only [CancellationException]
 * propagates.
 */
interface LegacyCloudDocRewritePort {
    suspend fun rewriteLegacyDocs(
        uid: String,
        maxDocs: Int,
    ): LegacyDocRewriteOutcome
}

/**
 * Counts from one rewrite pass; [reachedCap] means the per-run rewritten
 * cap was consumed, so remaining legacy docs wait for the next startup
 * run. [firstFailureErrorType] is the mapped bounded type of the first
 * per-doc or scan failure in the pass, or null when nothing failed.
 */
data class LegacyDocRewriteOutcome(
    val rewrittenDocs: Int = 0,
    val failedDocs: Int = 0,
    val reachedCap: Boolean = false,
    val firstFailureErrorType: OperationErrorType? = null,
)
