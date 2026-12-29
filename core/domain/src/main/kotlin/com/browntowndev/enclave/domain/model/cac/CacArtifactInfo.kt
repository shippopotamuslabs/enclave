package com.browntowndev.enclave.domain.model.cac

/**
 * One assembler-complete, unacked session artifact as listed by the daemon
 * artifact route (ENC-1091). [filename] preserves real Unicode; the
 * download's Content-Disposition does not, so this is the naming source.
 */
data class CacArtifactInfo(
    val artifactId: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
)

/** Raw artifact bytes with the daemon-reported content type. */
data class CacArtifactDownload(
    val bytes: ByteArray,
    val mimeType: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CacArtifactDownload) return false
        return mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * mimeType.hashCode() + bytes.contentHashCode()
}
