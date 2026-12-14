package com.browntowndev.enclave.core.infrastructure.data.download.remote

/**
 * Classifies HTTP download failures that should not be retried by WorkManager.
 * Client errors such as 404 indicate a bad catalog URL, not a transient network issue.
 * Integrity failures (SHA-256 or size verification against the catalog) are also
 * non-retryable: the same bytes reproduce the same verdict, so retrying only
 * burns bandwidth (ENC-837).
 */
object DownloadHttpErrors {
    private val INTEGRITY_FAILURE_MARKERS = listOf("SHA-256 hash mismatch", "Incomplete download")

    private val HTTP_STATUS_PATTERN = Regex("""HTTP (\d{3})""")
    private const val HTTP_CLIENT_ERROR_MIN = 400
    private const val HTTP_CLIENT_ERROR_MAX = 499

    fun isNonRetryable(message: String?): Boolean {
        if (message != null && INTEGRITY_FAILURE_MARKERS.any { it in message }) {
            return true
        }
        val code =
            message
                ?.let {
                    HTTP_STATUS_PATTERN
                        .find(it)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.toIntOrNull()
                }
                ?: return false
        return code in HTTP_CLIENT_ERROR_MIN..HTTP_CLIENT_ERROR_MAX && code !in RETRYABLE_CLIENT_ERROR_CODES
    }

    private val RETRYABLE_CLIENT_ERROR_CODES = setOf(408, 429)
}
