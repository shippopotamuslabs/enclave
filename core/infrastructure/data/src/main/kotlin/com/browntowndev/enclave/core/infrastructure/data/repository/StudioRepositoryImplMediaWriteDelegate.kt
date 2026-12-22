package com.browntowndev.enclave.core.infrastructure.data.repository
import android.content.Context
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaEntity
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class StudioRepositoryImplMediaWriteDelegate(
    private val studioMediaDao: StudioMediaDao,
    private val healer: SensitivePersistenceSelfHealer,
    private val mediaStore: EncryptedMediaFileStore,
    private val context: Context,
    private val getMediaById: suspend (String) -> StudioMediaAsset?,
    private val localPath: (String) -> String,
    private val triggerSync: () -> Unit,
) {
    suspend fun saveMedia(
        localUri: String,
        prompt: String,
        mediaType: String,
        albumId: String?,
        createdAt: Long?,
    ): StudioMediaAsset {
        val finalUri =
            withContext(Dispatchers.IO) {
                if (localUri.startsWith("file://")) {
                    val file = File(localPath(localUri))
                    if (file.exists() && file.absolutePath.contains(context.cacheDir.path)) {
                        val destinationFile = File(context.filesDir, file.name)
                        mediaStore.copyToEncryptedDestination(file, destinationFile)
                        file.delete()
                        "file://${destinationFile.absolutePath}"
                    } else {
                        localUri
                    }
                } else {
                    localUri
                }
            }

        val newId =
            java.util.UUID
                .randomUUID()
                .toString()
        val plain =
            StudioMediaEntity(
                id = newId,
                prompt = prompt,
                mediaUri = finalUri,
                mediaType = mediaType,
                createdAt = createdAt ?: System.currentTimeMillis(),
                albumId = albumId.toPersistentAlbumId(),
                pendingSync = 1,
            )
        studioMediaDao.insertMedia(SensitiveEntityFieldEncryptors.encrypt(plain, healer))
        triggerSync()
        return requireNotNull(getMediaById(newId)) {
            "Inserted media $newId could not be reloaded"
        }
    }

    suspend fun saveMedia(
        bytes: ByteArray,
        prompt: String,
        mediaType: String,
        albumId: String?,
        createdAt: Long?,
    ): StudioMediaAsset =
        withContext(Dispatchers.IO) {
            val extension = StudioMediaExtensionResolver.extensionFor(mediaType)
            val fileName = "studio_${UUID.randomUUID()}.$extension"
            val file = File(context.filesDir, fileName)
            mediaStore.writeEncryptedOrThrow(file, bytes)

            val persistedUri = "file://${file.absolutePath}"
            saveMedia(persistedUri, prompt, mediaType, albumId, createdAt)
        }

    suspend fun updateMedia(asset: StudioMediaAsset) {
        val existing = studioMediaDao.getMediaById(asset.id)
        val plain =
            StudioMediaEntity(
                id = asset.id,
                prompt = asset.prompt,
                mediaUri = asset.localUri,
                mediaType = asset.mediaType,
                createdAt = asset.createdAt,
                albumId = asset.albumId.toPersistentAlbumId(),
                remoteUrl = existing?.remoteUrl,
                remoteThumbnailUrl = existing?.remoteThumbnailUrl,
                syncStatus = existing?.syncStatus ?: "PENDING_UPLOAD",
                stagingRemoteUrl = existing?.stagingRemoteUrl,
                pendingSync = 1,
            )
        studioMediaDao.insertMedia(SensitiveEntityFieldEncryptors.encrypt(plain, healer))
        triggerSync()
    }

    suspend fun deleteMedia(id: String) {
        studioMediaDao.softDeleteById(id)
        triggerSync()
    }

    suspend fun materializeDownloadedMedia(
        id: String,
        bytes: ByteArray,
    ) {
        val raw = studioMediaDao.getMediaById(id) ?: return
        val plain = SensitiveEntityFieldEncryptors.decrypt(raw, healer, null)
        val extension = StudioMediaExtensionResolver.extensionFor(plain.mediaType)
        val file = File(context.filesDir, "studio_synced_$id.$extension")
        withContext(Dispatchers.IO) {
            mediaStore.writeEncryptedOrThrow(file, bytes)
        }

        val updated = plain.copy(mediaUri = "file://${file.absolutePath}")
        studioMediaDao.insertMedia(SensitiveEntityFieldEncryptors.encrypt(updated, healer))
    }
}
