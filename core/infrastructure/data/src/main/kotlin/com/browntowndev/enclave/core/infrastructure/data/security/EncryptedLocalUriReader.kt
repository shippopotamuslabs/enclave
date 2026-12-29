package com.browntowndev.enclave.core.infrastructure.data.security

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shared local URI reader for `content://` streams and encrypted `file://` files.
 * Runs blocking stream and decryption work on [Dispatchers.IO].
 */
internal suspend fun readEncryptedLocalUriBytes(
    context: Context,
    mediaStore: EncryptedMediaFileStore,
    uri: String,
    throwOnUnreadable: Boolean,
): ByteArray? =
    withContext(Dispatchers.IO) {
        if (uri.startsWith("content://")) {
            readContentUriBytes(context, uri, throwOnUnreadable)
        } else {
            readFileUriBytes(mediaStore, uri, throwOnUnreadable)
        }
    }

private fun readContentUriBytes(
    context: Context,
    uri: String,
    throwOnUnreadable: Boolean,
): ByteArray? {
    val stream = context.contentResolver.openInputStream(Uri.parse(uri))
    if (stream != null) return stream.use { it.readBytes() }
    if (throwOnUnreadable) throw IllegalStateException("Unable to open content stream for $uri")
    return null
}

private fun readFileUriBytes(
    mediaStore: EncryptedMediaFileStore,
    uri: String,
    throwOnUnreadable: Boolean,
): ByteArray? {
    val localFile = File(uri.removePrefix("file://"))
    if (!localFile.exists()) return null
    val bytes = mediaStore.readDecryptedOrNull(localFile)
    if (bytes != null) return bytes
    if (throwOnUnreadable) throw IllegalStateException("Local file not readable for $uri")
    return null
}
