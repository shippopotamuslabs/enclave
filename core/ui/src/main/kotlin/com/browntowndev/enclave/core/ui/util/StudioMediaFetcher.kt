package com.browntowndev.enclave.core.ui.util

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import java.net.URLDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import com.browntowndev.enclave.application.port.security.decryptBytesLegacyFallback

/**
 * A custom Coil [Fetcher] that handles transparent decryption of media assets
 * downloaded from Firebase Storage.
 */
class StudioMediaFetcher(
    private val url: String,
    private val cryptoManager: CryptoManagerPort,
    private val okHttpClient: OkHttpClient,
) : Fetcher {
    override suspend fun fetch(): FetchResult? =
        withContext(Dispatchers.IO) {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .build()

            val response = okHttpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                response.close()
                return@withContext null
            }

            val responseBody = response.body
            if (responseBody == null) {
                response.close()
                return@withContext null
            }
            val contentType = responseBody.contentType()?.toString()
            val encryptedBytes = responseBody.bytes()
            responseBody.close()

            // ENC-356 slice D: [MediaCloudSyncWorker] binds new blobs to the media row id.
            // The id travels in the download URL path (users/{uid}/media/{mediaId}), so it is
            // recovered here and used as the AAD context; legacy null-AAD blobs dual-read.
            val mediaId = extractMediaId(url)
            val decryptionResult =
                if (mediaId != null) {
                    cryptoManager.decryptBytesLegacyFallback(
                        encryptedBytes,
                        VaultAadContexts.cloudBlob("StudioMediaEntity", mediaId),
                    )
                } else {
                    cryptoManager.decryptBytes(encryptedBytes)
                }

            if (decryptionResult.isFailure) {
                return@withContext null
            }

            val decryptedBytes = decryptionResult.getOrThrow()
            val buffer = Buffer().write(decryptedBytes)

            SourceFetchResult(
                source =
                    ImageSource(
                        source = buffer,
                        fileSystem = okio.FileSystem.SYSTEM,
                    ),
                mimeType = contentType,
                dataSource = DataSource.NETWORK,
            )
        }

    companion object {
        /**
         * Recovers the media id from a Firebase Storage download URL of the form
         * `.../o/users%2F{uid}%2Fmedia%2F{mediaId}?alt=media...` (encoded or plain separators).
         * Returns null when the path carries no media segment.
         */
        internal fun extractMediaId(url: String): String? {
            val marker = "%2Fmedia%2F"
            val markerIndex = url.indexOf(marker, ignoreCase = true)
            val rawId =
                if (markerIndex >= 0) {
                    url.substring(markerIndex + marker.length)
                } else {
                    val plainMarker = "/media/"
                    val plainIndex = url.indexOf(plainMarker)
                    if (plainIndex < 0) return null
                    url.substring(plainIndex + plainMarker.length)
                }
            val candidate =
                rawId
                    .substringBefore('?')
                    .substringBefore('&')
                    .substringBefore('/')
                    .trim()
            if (candidate.isEmpty()) return null
            return runCatching { URLDecoder.decode(candidate, "UTF-8") }.getOrNull() ?: candidate
        }
    }

    class Factory(
        private val cryptoManager: CryptoManagerPort,
        private val okHttpClient: OkHttpClient,
    ) : Fetcher.Factory<Uri> {
        override fun create(
            data: Uri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            val urlString = data.toString()
            // Intercept Firebase Storage media URLs which are known to be encrypted
            // The pattern matches our storage path: users/{userId}/media/{mediaId}
            if (urlString.contains("firebasestorage.googleapis.com") && urlString.contains("%2Fmedia%2F")) {
                return StudioMediaFetcher(urlString, cryptoManager, okHttpClient)
            }
            return null
        }
    }
}
