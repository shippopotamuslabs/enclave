package com.browntowndev.enclave.core.infrastructure.data.media

import android.content.Context
import android.net.Uri
import com.browntowndev.enclave.core.infrastructure.data.security.DecryptFailedException
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CachedImageAttachmentStorage
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
    ) : ImageAttachmentStoragePort {
        companion object {
            private const val STORAGE_DIR_NAME = "chat-images"
        }

        override suspend fun stageImage(sourceUri: String): String =
            withContext(Dispatchers.IO) {
                val uri = URI(sourceUri)
                val storageDir = File(context.filesDir, STORAGE_DIR_NAME).apply { mkdirs() }
                val outputFile = File(storageDir, buildOutputFileName(uri))

                val sourceBytes =
                    openInputStream(uri).use { input ->
                        requireNotNull(input) { "Unable to open image stream" }.readBytes()
                    }
                // Re-staging an already-encrypted file decrypts in memory first;
                // locked/corrupt sources fail closed and no staged file is written.
                mediaStore.writeEncryptedOrThrow(outputFile, stagedSourceBytes(sourceBytes))

                outputFile.toURI().toString()
            }

        override suspend fun readImageBytes(sourceUri: String): MediaFileReadResult =
            withContext(Dispatchers.IO) {
                mediaStore.readDecrypted(File(URI(sourceUri)))
            }

        private fun stagedSourceBytes(stored: ByteArray): ByteArray {
            if (!mediaStore.isEncrypted(stored)) return stored
            return when (val read = mediaStore.decryptStoredBytes(stored)) {
                is MediaFileReadResult.Ok -> read.bytes
                MediaFileReadResult.Locked -> throw EncryptionLockedException("Encryption session locked")
                is MediaFileReadResult.Corrupt ->
                    throw DecryptFailedException("Failed to decrypt media file: ${read.message}", null)
                MediaFileReadResult.NotFound -> stored
            }
        }

        private fun buildOutputFileName(uri: URI): String {
            val suffix =
                when (uri.scheme?.lowercase()) {
                    "content" ->
                        when (context.contentResolver.getType(Uri.parse(uri.toString()))) {
                            "image/png" -> ".png"
                            "image/webp" -> ".webp"
                            "image/gif" -> ".gif"
                            "image/heic" -> ".heic"
                            "image/heif" -> ".heif"
                            "image/jpeg" -> ".jpg"
                            else -> extractSuffix(uri) ?: ".img"
                        }
                    else ->
                        when (extractSuffix(uri)) {
                            ".png", ".webp", ".gif", ".heic", ".heif", ".jpg", ".jpeg" -> extractSuffix(uri)
                            else -> ".img"
                        }
                }
            return "chat-image-${UUID.randomUUID()}$suffix"
        }

        private fun openInputStream(uri: URI) =
            when (uri.scheme?.lowercase()) {
                "file", null, "" -> File(uri).inputStream()
                else -> context.contentResolver.openInputStream(Uri.parse(uri.toString()))
            }

        private fun extractSuffix(uri: URI): String? {
            val path = uri.path ?: return null
            val fileName = File(path).name
            val index = fileName.lastIndexOf('.')
            return if (index >= 0 && index < fileName.lastIndex) fileName.substring(index) else null
        }
    }
