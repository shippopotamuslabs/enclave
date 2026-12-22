package com.browntowndev.enclave.core.infrastructure.data.media

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.browntowndev.enclave.application.port.media.MediaSaverPort
import com.browntowndev.enclave.core.infrastructure.data.security.DecryptFailedException
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

class AndroidMediaSaver
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
    ) : MediaSaverPort {
        override suspend fun saveToGallery(
            localUri: String,
            mediaType: MediaCapability,
        ): Result<String> =
            withContext(Dispatchers.IO) {
                runCatching { saveToGalleryInternal(localUri, mediaType) }
            }

        private fun saveToGalleryInternal(
            localUri: String,
            mediaType: MediaCapability,
        ): String {
            val file = resolveLocalMediaFile(localUri)
            if (!file.exists()) {
                throw IllegalStateException("Local file not found: $localUri")
            }

            val contentValues = buildContentValues(fileName = file.name, mediaType = mediaType)
            val collectionUri = collectionUriFor(mediaType)

            val resolver = context.contentResolver
            val outputUri =
                resolver.insert(collectionUri, contentValues)
                    ?: throw IllegalStateException("Failed to create new MediaStore record")

            // ENC-356 slice C: decrypt in memory only; plaintext goes to
            // MediaStore (user-visible gallery), never back to a local path.
            val plaintextBytes = readPlaintextOrThrow(file = file, localUri = localUri)
            writePlaintext(resolver = resolver, outputUri = outputUri, plaintextBytes = plaintextBytes)

            return outputUri.toString()
        }

        private fun buildContentValues(
            fileName: String,
            mediaType: MediaCapability,
        ): ContentValues =
            ContentValues().apply {
                val timestamp = System.currentTimeMillis() / 1000
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.DATE_ADDED, timestamp)
                put(MediaStore.MediaColumns.DATE_MODIFIED, timestamp)

                if (mediaType == MediaCapability.IMAGE) {
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Enclave")
                } else {
                    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Enclave")
                }
            }

        private fun collectionUriFor(mediaType: MediaCapability) =
            if (mediaType == MediaCapability.IMAGE) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }

        /** Locked/corrupt reads throw typed failures (runCatching -> Result.failure). */
        private fun readPlaintextOrThrow(
            file: java.io.File,
            localUri: String,
        ): ByteArray =
            when (val result = mediaStore.readDecrypted(file)) {
                is MediaFileReadResult.Ok -> result.bytes
                MediaFileReadResult.NotFound ->
                    throw IllegalStateException("Local file not found: $localUri")
                MediaFileReadResult.Locked ->
                    throw EncryptionLockedException("Encryption session locked")
                is MediaFileReadResult.Corrupt ->
                    throw DecryptFailedException("Failed to decrypt media file: ${result.message}", null)
            }

        private fun writePlaintext(
            resolver: android.content.ContentResolver,
            outputUri: android.net.Uri,
            plaintextBytes: ByteArray,
        ) {
            resolver.openOutputStream(outputUri)?.use { output ->
                output.write(plaintextBytes)
            } ?: throw IllegalStateException("Failed to open output stream to MediaStore")
        }
    }
