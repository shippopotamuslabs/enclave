package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.StudioAlbumAsset
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.security.readEncryptedLocalUriBytes
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryFileExtensionResolver
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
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

/**
 * Persistence dependencies for [StudioRepositoryImpl] (ENC-1064):
 * bundles the DAO/transaction part of the constructor graph behind one
 * `@Inject` holder so the impl stays within Detekt's LongParameterList
 * limit. Hilt provides this holder like any other `@Inject` class; tests
 * construct it directly with fakes.
 */
@Singleton
class StudioPersistenceDeps
    @Inject
    constructor(
        val libraryItemDao: LibraryItemDao,
        val libraryItemMutationDao: LibraryItemMutationDao,
        val libraryFolderDao: LibraryFolderDao,
        val transactionProvider: TransactionProviderPort,
        val cleanupDao: CleanupDao,
        val libraryItemStateDao: LibraryItemStateDao,
    )

/** Support dependencies for [StudioRepositoryImpl] (ENC-1064; same holder pattern as [StudioPersistenceDeps]). */
@Singleton
class StudioSupportDeps
    @Inject
    constructor(
        val syncTrigger: CloudSyncTrigger,
        val healer: SensitivePersistenceSelfHealer,
        val readRepairApplier: SensitiveRoomReadRepairApplier,
        val activeGenerationPersistence: ActiveStudioGenerationPersistence,
    )

/** Media dependencies for [StudioRepositoryImpl] (ENC-1064; split from [StudioSupportDeps] so no holder reaches the parameter threshold). */
@Singleton
class StudioMediaDeps
    @Inject
    constructor(
        val mediaStore: EncryptedMediaFileStore,
        @param:ApplicationContext val context: Context,
        val ingestLibraryItem: IngestLibraryItemUseCase,
    )

// ENC-1433: implements StudioPort in full; the function count mirrors that port surface while delegates own the internal logic.
@Suppress("TooManyFunctions")
@Singleton
class StudioRepositoryImpl
    @Inject
    constructor(
        private val persistence: StudioPersistenceDeps,
        private val support: StudioSupportDeps,
        private val media: StudioMediaDeps,
    ) : StudioPort {
        private val libraryItemDao: LibraryItemDao get() = persistence.libraryItemDao
        private val libraryItemMutationDao: LibraryItemMutationDao get() = persistence.libraryItemMutationDao
        private val libraryFolderDao: LibraryFolderDao get() = persistence.libraryFolderDao
        private val transactionProvider: TransactionProviderPort get() = persistence.transactionProvider
        private val cleanupDao: CleanupDao get() = persistence.cleanupDao
        private val libraryItemStateDao: LibraryItemStateDao get() = persistence.libraryItemStateDao
        private val syncTrigger: CloudSyncTrigger get() = support.syncTrigger
        private val healer: SensitivePersistenceSelfHealer get() = support.healer
        private val readRepairApplier: SensitiveRoomReadRepairApplier get() = support.readRepairApplier
        private val activeGenerationPersistence: ActiveStudioGenerationPersistence get() = support.activeGenerationPersistence
        private val mediaStore: EncryptedMediaFileStore get() = media.mediaStore
        private val context: Context get() = media.context
        private val ingestLibraryItem: IngestLibraryItemUseCase get() = media.ingestLibraryItem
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
                persistence =
                    StudioMediaWritePersistenceDeps(
                        libraryItemMutationDao = libraryItemMutationDao,
                        libraryItemStateDao = libraryItemStateDao,
                        mediaStore = mediaStore,
                        context = context,
                    ),
                operations =
                    StudioMediaWriteOperationsDeps(
                        getMediaById = { id -> getMediaById(id) },
                        localPath = { localUri -> localPath(localUri) },
                        triggerSync = { triggerSync() },
                        ingestLibraryItem = ingestLibraryItem,
                    ),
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

                val extension = LibraryFileExtensionResolver.extensionFor(LibraryMimeResolver.mimeTypeForMediaType(mediaType), mediaType)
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
            readEncryptedLocalUriBytes(context, mediaStore, localUri, throwOnUnreadable = false)

        private fun LibraryItemEntity.toStudioMediaDomain(readRepairs: MutableList<SensitiveRoomReadRepair>?): StudioMediaAsset {
            val e = SensitiveEntityFieldEncryptors.decrypt(this, healer, readRepairs)
            return StudioMediaAsset(
                id = e.id,
                localUri = e.localUri,
                previewUri = e.previewUri,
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
