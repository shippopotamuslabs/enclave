package com.browntowndev.enclave.core.infrastructure.data.download

/**
 * Shared post-processing progress math (ENC-791): null when the total is
 * missing or non-positive, otherwise the extracted/total ratio with the
 * extracted byte count floored at zero and the ratio clamped to 0..1. The
 * WorkInfo copy in [DownloadWorkChainObserver] and the ObservedDownloadWork
 * copy in WorkProgressParser both delegate here; only their progress-bag
 * types differ.
 */
internal fun postProcessProgressFraction(
    totalBytes: Long,
    extractedBytes: Long,
): Float? {
    if (totalBytes <= 0L) {
        return null
    }
    return (extractedBytes.coerceAtLeast(0L).toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}
