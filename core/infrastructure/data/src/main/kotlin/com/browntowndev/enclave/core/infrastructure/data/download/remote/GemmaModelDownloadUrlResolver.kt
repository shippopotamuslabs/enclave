package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

/**
 * Short-lived Hugging Face CDN signed URL resolved by the backend for Gemma.
 *
 * @property url The signed CDN download URL (an `*.hf.co` host). No HF token
 *   is attached client-side; Range requests against this URL are resumable.
 * @property expiresAtMillis Epoch millis at which the URL expires.
 */
internal data class ResolvedGemmaDownloadUrl(
    val url: String,
    val expiresAtMillis: Long,
)

/**
 * Seam for the `resolveGemmaDownloadUrl` Firebase callable (v1).
 *
 * Request data: `{ fileName: string }` — just the validated catalog file name.
 * Repo/revision are pinned server-side against an allowlist, because the
 * callable holds Sean's HF token in Secret Manager; the token never reaches
 * the client.
 *
 * Response: `{ url: string, expiresAtMillis: number }`. Callable failures
 * (unauthenticated, permission-denied for non-subscribers, invalid-argument,
 * failed-precondition) propagate to the caller so the download fails visibly;
 * there is intentionally no public-URL fallback.
 */
internal interface GemmaModelDownloadUrlResolver {
    /**
     * Resolves a signed HF CDN download URL for [fileName].
     * @throws Exception when the callable fails or the response is malformed.
     */
    suspend fun resolveGemmaDownloadUrl(fileName: String): ResolvedGemmaDownloadUrl
}

/**
 * [GemmaModelDownloadUrlResolver] backed by the real `resolveGemmaDownloadUrl` callable.
 */
internal class FirebaseGemmaModelDownloadUrlResolver(
    private val functions: FirebaseFunctions,
) : GemmaModelDownloadUrlResolver {
    override suspend fun resolveGemmaDownloadUrl(fileName: String): ResolvedGemmaDownloadUrl {
        val result =
            functions
                .getHttpsCallable(CALLABLE_NAME)
                .call(mapOf(REQUEST_FILE_NAME to fileName))
                .await()
        val payload =
            result.data as? Map<*, *>
                ?: throw IllegalStateException("resolveGemmaDownloadUrl returned a malformed response")
        val url =
            payload[RESPONSE_URL] as? String
                ?: throw IllegalStateException("resolveGemmaDownloadUrl response is missing 'url'")
        require(url.isNotBlank()) { "resolveGemmaDownloadUrl response has a blank 'url'" }
        val expiresAtMillis =
            (payload[RESPONSE_EXPIRES_AT_MILLIS] as? Number)?.toLong()
                ?: throw IllegalStateException("resolveGemmaDownloadUrl response is missing 'expiresAtMillis'")
        return ResolvedGemmaDownloadUrl(url = url, expiresAtMillis = expiresAtMillis)
    }

    companion object {
        const val CALLABLE_NAME = "resolveGemmaDownloadUrl"

        private const val REQUEST_FILE_NAME = "fileName"
        private const val RESPONSE_URL = "url"
        private const val RESPONSE_EXPIRES_AT_MILLIS = "expiresAtMillis"
    }
}
