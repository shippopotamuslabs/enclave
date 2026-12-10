package com.browntowndev.enclave.core.ui.util

import coil3.ImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import java.io.File
import java.net.URI
import java.net.URLConnection

/**
 * Coil fetcher for local media files encrypted at rest (ENC-356 slice C).
 *
 * Intercepts `file://` models whose path lives under an app-managed root
 * (filesDir, cacheDir, external files dir) and decrypts in memory — the
 * plaintext bytes never touch disk. Legacy plaintext files under those roots
 * are served in memory only while the vault is unlocked (no migration here;
 * the `:core:infrastructure:data` storage layer migrates on its own reads). While locked, or
 * on corrupt ciphertext, fetch returns null so Coil surfaces its error state
 * instead of pixels: fail closed, never the ciphertext bytes.
 */
class EncryptedLocalMediaFetcher(
    private val file: File,
    private val cipher: EncryptedMediaFileCipher,
) : Fetcher {
    override suspend fun fetch(): FetchResult? =
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            val stored = file.readBytes()
            when (val read = cipher.decryptStored(stored)) {
                is MediaFileReadResult.Ok -> {
                    SourceFetchResult(
                        source =
                            ImageSource(
                                source = Buffer().write(read.bytes),
                                fileSystem = okio.FileSystem.SYSTEM,
                            ),
                        mimeType = URLConnection.guessContentTypeFromName(file.name),
                        dataSource = DataSource.DISK,
                    )
                }
                MediaFileReadResult.Locked,
                is MediaFileReadResult.Corrupt,
                MediaFileReadResult.NotFound,
                -> null
            }
        }

    class Factory(
        private val cipher: EncryptedMediaFileCipher,
        private val managedRoots: List<File>,
    ) : Fetcher.Factory<Uri> {
        override fun create(
            data: Uri,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher? {
            val uriString = data.toString()
            val parsed =
                try {
                    URI(uriString)
                } catch (_: Exception) {
                    return null
                }
            if (!parsed.scheme.equals("file", ignoreCase = true)) return null
            val path = parsed.path ?: return null
            val file = File(path)
            val underManagedRoot =
                managedRoots.any { root ->
                    val prefix = root.absolutePath.trimEnd(File.separatorChar) + File.separatorChar
                    file.absolutePath.startsWith(prefix)
                }
            return if (underManagedRoot) EncryptedLocalMediaFetcher(file, cipher) else null
        }
    }
}
