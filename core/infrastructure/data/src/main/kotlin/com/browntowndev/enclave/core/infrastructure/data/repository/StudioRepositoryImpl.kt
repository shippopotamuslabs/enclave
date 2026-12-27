package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.StudioAlbumAsset
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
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
        private val libraryItemDao: LibraryItemDao,
        private val libraryItemMutationDao: LibraryItemMutationDao,
        private val libraryItemSyncDao: LibraryItemSyncDao,
        private val libraryFolderDao: LibraryFolderDao,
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
                libraryItemMutationDao = libraryItemMutationDao,
                libraryFolderDao = libraryFolderDao,
                transactionProvider = transactionProvider,
                healer = healer,
                triggerSync = { triggerSync() },
            )
        private val mediaWriteDelegate =
            StudioRepositoryImplMediaWriteDelegate(
                libraryItemDao = libraryItemDao,
                libraryItemMutationDao = libraryItemMutationDao,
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
            libraryItemDao.observeItems("MEDIA").mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out =
                    entities.map { entity ->
                        val cacheKey = entity.id
                        val cached = decryptedMediaCache[cacheKey]
                        if (cached != null && cached.first == entity.updatedAt) {
                            cached.second
                        } else {
                            entity.toStudioMediaDomain(repairs).also { domain ->
                                decryptedMediaCache[cacheKey] = entity.updatedAt to domain
                            }
                        }
                    }
                readRepairApplier.apply(repairs)
                out
            }

        override fun observeAllAlbums(): Flow<List<StudioAlbumAsset>> =
            libraryFolderDao.observeFolders("MEDIA").mapLatest { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { it.toStudioAlbumDomain(repairs) }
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
                cleanupDao.deleteLibraryItemsBySourceKind("STUDIO_MEDIA")
                cleanupDao.deleteLibraryFoldersBySegment("MEDIA")
            }
            syncTrigger.triggerCloudMediaPurge(purgeCutoffMillis)
        }

        override suspend fun getMediaById(id: String): StudioMediaAsset? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out =
                libraryItemDao
                    .getItemById(id)
                    ?.takeIf { it.segment == "MEDIA" && it.sourceKind == "STUDIO_MEDIA" }
                    ?.toStudioMediaDomain(repairs)
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun getMediaPendingDownload(): List<StudioMediaAsset> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out =
                libraryItemSyncDao
                    .getBySyncStatus(syncStatus = "UPLOADED", segment = "MEDIA", sourceKind = "STUDIO_MEDIA")
                    .map { it.toStudioMediaDomain(repairs) }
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

        private fun LibraryItemEntity.toStudioMediaDomain(readRepairs: MutableList<SensitiveRoomReadRepair>?): StudioMediaAsset {
            val e = SensitiveEntityFieldEncryptors.decrypt(this, healer, readRepairs)
            return StudioMediaAsset(
                id = e.id,
                localUri = e.localUri,
                remoteUrl = e.remoteUrl,
                prompt = e.prompt ?: e.title,
                mediaType = e.mediaType ?: "IMAGE",
                createdAt = e.createdAt,
                albumId = e.folderId,
            )
        }

        private fun LibraryFolderEntity.toStudioAlbumDomain(readRepairs: MutableList<SensitiveRoomReadRepair>?): StudioAlbumAsset {
            val e = SensitiveEntityFieldEncryptors.decrypt(this, healer, readRepairs)
            return StudioAlbumAsset(
                id = e.id,
                name = e.name,
            )
        }
    }
