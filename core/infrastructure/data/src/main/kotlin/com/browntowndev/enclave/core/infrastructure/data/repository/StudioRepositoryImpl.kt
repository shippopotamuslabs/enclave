package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.StudioAlbumAsset
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioAlbumDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioAlbumEntity
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaDao
import com.browntowndev.enclave.core.infrastructure.data.local.StudioMediaEntity
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Suppress("TooManyFunctions")
@Singleton
class StudioRepositoryImpl
    // ENC-943 (LongParameterList, 10 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val studioMediaDao: StudioMediaDao,
        private val studioAlbumDao: StudioAlbumDao,
        private val transactionProvider: TransactionProviderPort,
        private val cleanupDao: CleanupDao,
        private val syncTrigger: CloudSyncTrigger,
        private val healer: SensitivePersistenceSelfHealer,
        private val readRepairApplier: SensitiveRoomReadRepairApplier,
        private val activeGenerationPersistence: ActiveStudioGenerationPersistence,
        private val mediaStore: EncryptedMediaFileStore,
        @param:ApplicationContext private val context: Context,
    ) : StudioPort {
        // ENC-780: sanctioned per the rule's contract record - singleton repository owns its scope for its lifetime.
        private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val generationDelegate =
            StudioRepositoryImplGenerationDelegate(
                activeGenerationPersistence = activeGenerationPersistence,
                repositoryScope = repositoryScope,
            )
        private val albumDelegate =
            StudioRepositoryImplAlbumDelegate(
                studioMediaDao = studioMediaDao,
                studioAlbumDao = studioAlbumDao,
                transactionProvider = transactionProvider,
                healer = healer,
                triggerSync = { triggerSync() },
            )
        private val mediaWriteDelegate =
            StudioRepositoryImplMediaWriteDelegate(
                studioMediaDao = studioMediaDao,
                healer = healer,
                mediaStore = mediaStore,
                context = context,
                getMediaById = { id -> getMediaById(id) },
                localPath = { localUri -> localPath(localUri) },
                triggerSync = { triggerSync() },
            )
        private val ephemeralDelegate = StudioRepositoryImplEphemeralDelegate()

        private fun triggerSync() = syncTrigger.trigger()

        private val decryptedMediaCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, StudioMediaAsset>>()

        init {
            repositoryScope.launch {
                reconcilePersistedActiveGeneration()
            }
        }

        override fun observeAllMedia(): Flow<List<StudioMediaAsset>> =
            studioMediaDao.getAllMedia().mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out =
                    entities.map { entity ->
                        val cacheKey = entity.id
                        val cached = decryptedMediaCache[cacheKey]
                        if (cached != null && cached.first == entity.updatedAt) {
                            cached.second
                        } else {
                            entity.toDomain(repairs).also { domain ->
                                decryptedMediaCache[cacheKey] = entity.updatedAt to domain
                            }
                        }
                    }
                readRepairApplier.apply(repairs)
                out
            }

        override fun observeAllAlbums(): Flow<List<StudioAlbumAsset>> =
            studioAlbumDao.observeAllAlbums().mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { it.toDomain(repairs) }
                readRepairApplier.apply(repairs)
                out
            }

        override fun observeEphemeralMedia(): Flow<List<StudioMediaAsset>> = ephemeralDelegate.ephemeralMedia

        override fun observeGenerationError(): Flow<String?> = generationDelegate.generationError

        override fun observeGenerationProgress(): Flow<ImageGenerationProgress?> = generationDelegate.generationProgress

        override fun observeActiveGeneration(): Flow<ActiveStudioGeneration?> = generationDelegate.activeGeneration

        override suspend fun reportGenerationError(message: String?) {
            generationDelegate.reportGenerationError(message)
        }

        override suspend fun clearGenerationError() {
            generationDelegate.clearGenerationError()
        }

        override fun reportGenerationProgress(progress: ImageGenerationProgress?) {
            generationDelegate.reportGenerationProgress(progress)
        }

        override fun clearGenerationProgress() {
            generationDelegate.clearGenerationProgress()
        }

        @Synchronized
        override fun reportActiveGeneration(generation: ActiveStudioGeneration): Boolean =
            generationDelegate.reportActiveGeneration(generation)

        @Synchronized
        override fun hasActiveGeneration(): Boolean = generationDelegate.hasActiveGeneration()

        @Synchronized
        override fun clearActiveGeneration() {
            generationDelegate.clearActiveGeneration()
        }

        @Synchronized
        override fun clearActiveGenerationIfOwned(generationId: String): Boolean =
            generationDelegate.clearActiveGenerationIfOwned(generationId)

        @Synchronized
        override fun clearGenerationProgressIfOwned(generationId: String): Boolean =
            generationDelegate.clearGenerationProgressIfOwned(generationId)

        override suspend fun reconcilePersistedActiveGeneration() {
            generationDelegate.reconcilePersistedActiveGeneration()
        }

        override suspend fun addEphemeralMedia(asset: StudioMediaAsset) {
            ephemeralDelegate.addEphemeralMedia(asset)
        }

        override suspend fun updateEphemeralMedia(asset: StudioMediaAsset) {
            ephemeralDelegate.updateEphemeralMedia(asset)
        }

        override suspend fun removeEphemeralMedia(id: String) {
            ephemeralDelegate.removeEphemeralMedia(id)
        }

        override suspend fun saveMedia(
            localUri: String,
            prompt: String,
            mediaType: String,
            albumId: String?,
            createdAt: Long?,
        ): StudioMediaAsset = mediaWriteDelegate.saveMedia(localUri, prompt, mediaType, albumId, createdAt)

        override suspend fun saveMedia(
            bytes: ByteArray,
            prompt: String,
            mediaType: String,
            albumId: String?,
            createdAt: Long?,
        ): StudioMediaAsset = mediaWriteDelegate.saveMedia(bytes, prompt, mediaType, albumId, createdAt)

        override suspend fun updateMedia(asset: StudioMediaAsset) {
            mediaWriteDelegate.updateMedia(asset)
        }

        override suspend fun promoteEphemeralMedia(
            id: String,
            albumId: String?,
        ): StudioMediaAsset {
            val ephemeral =
                ephemeralDelegate.ephemeralMedia.value.find { it.id == id }
                    ?: throw IllegalArgumentException("Ephemeral media not found: $id")

            val savedAsset =
                saveMedia(
                    localUri = ephemeral.localUri,
                    prompt = ephemeral.prompt,
                    mediaType = ephemeral.mediaType,
                    albumId = albumId,
                    createdAt = ephemeral.createdAt,
                )

            removeEphemeralMedia(id)

            return savedAsset
        }

        override suspend fun cacheEphemeralMedia(
            bytes: ByteArray,
            mediaType: String,
        ): String =
            withContext(Dispatchers.IO) {
                val ephemeralDir = File(context.cacheDir, "studio_ephemeral")
                if (!ephemeralDir.exists()) {
                    ephemeralDir.mkdirs()
                }

                val extension = StudioMediaExtensionResolver.extensionFor(mediaType)
                val fileName = "ephemeral_${UUID.randomUUID()}.$extension"
                val file = File(ephemeralDir, fileName)
                mediaStore.writeEncryptedOrThrow(file, bytes)
                "file://${file.absolutePath}"
            }

        override suspend fun clearEphemeralCache() {
            if (hasActiveGeneration()) {
                throw IllegalStateException("Cannot clear ephemeral cache while generation is active")
            }
            withContext(Dispatchers.IO) {
                val ephemeralDir = File(context.cacheDir, "studio_ephemeral")
                if (ephemeralDir.exists()) {
                    ephemeralDir.deleteRecursively()
                }
            }
            ephemeralDelegate.ephemeralMedia.value = emptyList()
            generationDelegate.generationError.value = null
            generationDelegate.generationProgress.update { null }
        }

        override suspend fun clearInMemoryCaches() {
            decryptedMediaCache.clear()
            ephemeralDelegate.ephemeralMedia.value = emptyList()
            generationDelegate.generationError.value = null
            generationDelegate.generationProgress.value = null
            clearActiveGeneration()
        }

        override suspend fun deleteMedia(id: String) {
            mediaWriteDelegate.deleteMedia(id)
        }

        override suspend fun deleteAllMedia() {
            val purgeCutoffMillis = System.currentTimeMillis()
            transactionProvider.runInTransaction {
                cleanupDao.deleteStudioMedia()
                cleanupDao.deleteStudioAlbums()
            }
            syncTrigger.triggerCloudMediaPurge(purgeCutoffMillis)
        }

        override suspend fun getMediaById(id: String): StudioMediaAsset? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = studioMediaDao.getMediaById(id)?.toDomain(repairs)
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun getMediaPendingDownload(): List<StudioMediaAsset> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out =
                studioMediaDao
                    .getUploaded()
                    .map { it.toDomain(repairs) }
                    .filter { asset -> !asset.remoteUrl.isNullOrBlank() && !localFileExists(asset.localUri) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun materializeDownloadedMedia(
            id: String,
            bytes: ByteArray,
        ) {
            mediaWriteDelegate.materializeDownloadedMedia(id, bytes)
        }

        private fun localFileExists(localUri: String): Boolean {
            if (localUri.startsWith("content://")) {
                return runCatching {
                    context.contentResolver.openInputStream(android.net.Uri.parse(localUri))?.use { true } ?: false
                }.getOrDefault(false)
            }
            val path = localPath(localUri)
            if (path.isBlank() || path.startsWith("http")) return false
            return File(path).exists()
        }

        private fun localPath(localUri: String): String = localUri.replace("file://", "")

        override suspend fun createAlbum(name: String): String = albumDelegate.createAlbum(name)

        override suspend fun renameAlbum(
            id: String,
            name: String,
        ) {
            albumDelegate.renameAlbum(id, name)
        }

        override suspend fun deleteAlbum(id: String) {
            albumDelegate.deleteAlbum(id)
        }

        override suspend fun moveMediaToAlbum(
            mediaIds: List<String>,
            albumId: String,
        ) {
            albumDelegate.moveMediaToAlbum(mediaIds, albumId)
        }

        override suspend fun readMediaBytes(localUri: String): ByteArray? =
            withContext(Dispatchers.IO) {
                if (localUri.startsWith("content://")) {
                    return@withContext context.contentResolver.openInputStream(android.net.Uri.parse(localUri))?.use { it.readBytes() }
                }

                val path = localPath(localUri)
                val file = File(path)
                if (file.exists()) {
                    mediaStore.readDecryptedOrNull(file)
                } else {
                    null
                }
            }

        private fun StudioMediaEntity.toDomain(readRepairs: MutableList<SensitiveRoomReadRepair>?): StudioMediaAsset {
            val e = SensitiveEntityFieldEncryptors.decrypt(this, healer, readRepairs)
            return StudioMediaAsset(
                id = e.id,
                localUri = e.mediaUri,
                remoteUrl = e.remoteUrl,
                prompt = e.prompt,
                mediaType = e.mediaType,
                createdAt = e.createdAt,
                albumId = e.albumId,
            )
        }

        private fun StudioAlbumEntity.toDomain(readRepairs: MutableList<SensitiveRoomReadRepair>?): StudioAlbumAsset {
            val e = SensitiveEntityFieldEncryptors.decrypt(this, healer, readRepairs)
            return StudioAlbumAsset(
                id = e.id,
                name = e.name,
            )
        }
    }
