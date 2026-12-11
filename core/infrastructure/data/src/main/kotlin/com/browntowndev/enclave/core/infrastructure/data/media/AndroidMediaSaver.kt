package com.browntowndev.enclave.core.infrastructure.data.media

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.browntowndev.enclave.core.infrastructure.data.security.DecryptFailedException
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import com.browntowndev.enclave.application.port.media.MediaSaverPort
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
                runCatching {
                    val file = resolveLocalMediaFile(localUri)
                    if (!file.exists()) {
                        throw IllegalStateException("Local file not found: $localUri")
                    }

                    val contentValues =
                        ContentValues().apply {
                            val timestamp = System.currentTimeMillis() / 1000
                            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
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

                    val collectionUri =
                        if (mediaType == MediaCapability.IMAGE) {
                            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        } else {
                            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        }

                    val resolver = context.contentResolver
                    val outputUri =
                        resolver.insert(collectionUri, contentValues)
                            ?: throw IllegalStateException("Failed to create new MediaStore record")

                    // ENC-356 slice C: decrypt in memory only; plaintext goes to
                    // MediaStore (user-visible gallery), never back to a local path.
                    // Locked/corrupt throw typed failures (runCatching -> Result.failure).
                    val plaintextBytes =
                        mediaStore.readDecrypted(file).let { result ->
                            when (result) {
                                is MediaFileReadResult.Ok -> result.bytes
                                MediaFileReadResult.NotFound ->
                                    throw IllegalStateException("Local file not found: $localUri")
                                MediaFileReadResult.Locked ->
                                    throw EncryptionLockedException("Encryption session locked")
                                is MediaFileReadResult.Corrupt ->
                                    throw DecryptFailedException("Failed to decrypt media file: ${result.message}", null)
                            }
                        }
                    resolver.openOutputStream(outputUri)?.use { output ->
                        output.write(plaintextBytes)
                    } ?: throw IllegalStateException("Failed to open output stream to MediaStore")

                    outputUri.toString()
                }
            }
    }
