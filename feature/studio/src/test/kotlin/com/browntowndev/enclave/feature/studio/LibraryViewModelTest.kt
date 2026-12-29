package com.browntowndev.enclave.feature.studio

import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.StudioAlbumAsset
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.port.repository.StudioPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    fun libraryViewModel() =
        LibraryViewModel(
            albumDeps =
                LibraryAlbumDeps(
                    observeStudioAlbums = com.browntowndev.enclave.application.usecase.studio.ObserveStudioAlbumsUseCase(repository),
                    observeStudioMedia = com.browntowndev.enclave.application.usecase.studio.ObserveStudioMediaUseCase(repository),
                    shareStudioMedia = com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase(shareMediaPort),
                    observeDefaultModelAssignments =
                        com.browntowndev.enclave.application.usecase.studio.ObserveDefaultModelAssignmentsUseCase(defaultModelRepository),
                    createStudioAlbum = com.browntowndev.enclave.application.usecase.studio.CreateStudioAlbumUseCase(repository),
                    getLibraryItemById = com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase(libraryItemPort),
                ),
            mediaDeps =
                LibraryMediaDeps(
                    renameStudioAlbum = com.browntowndev.enclave.application.usecase.studio.RenameStudioAlbumUseCase(repository),
                    deleteStudioMedia = com.browntowndev.enclave.application.usecase.studio.DeleteStudioMediaUseCase(repository),
                    deleteStudioAlbum = com.browntowndev.enclave.application.usecase.studio.DeleteStudioAlbumUseCase(repository),
                    moveStudioMediaToAlbum = com.browntowndev.enclave.application.usecase.studio.MoveStudioMediaToAlbumUseCase(repository),
                    generateLibraryPreview =
                        com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase(previewPort),
                ),
            documentDeps =
                LibraryDocumentsDeps(
                    observeLibraryItems =
                        com.browntowndev.enclave.application.usecase.library.ObserveLibraryItemsUseCase(libraryItemPort),
                    observeLibraryFolders =
                        com.browntowndev.enclave.application.usecase.library.ObserveLibraryFoldersUseCase(documentFolderPort),
                ),
            documentFolderActions =
                LibraryDocumentFolderActions(
                    createLibraryFolder =
                        com.browntowndev.enclave.application.usecase.library.CreateLibraryFolderUseCase(documentFolderPort),
                    renameLibraryFolder =
                        com.browntowndev.enclave.application.usecase.library.RenameLibraryFolderUseCase(documentFolderPort),
                    deleteLibraryFolder =
                        com.browntowndev.enclave.application.usecase.library.DeleteLibraryFolderUseCase(documentFolderPort),
                ),
            documentItemActions =
                LibraryDocumentItemActions(
                    moveLibraryItemsToFolder =
                        com.browntowndev.enclave.application.usecase.library.MoveLibraryItemsToFolderUseCase(libraryItemPort, documentFolderPort),
                    setLibraryItemPinned =
                        com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedUseCase(libraryItemPort),
                    deleteLibraryItems =
                        com.browntowndev.enclave.application.usecase.library.DeleteLibraryItemsUseCase(libraryItemPort),
                    recordLibraryItemOpened =
                        com.browntowndev.enclave.application.usecase.library.RecordLibraryItemOpenedUseCase(
                            libraryItemPort,
                            com.browntowndev.enclave.domain.util.SystemClock(),
                        ),
                    shareLibraryDocuments =
                        com.browntowndev.enclave.application.usecase.library.ShareLibraryDocumentsUseCase(
                            com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase(
                                libraryItemPort,
                                com.browntowndev.enclave.core.testing.FakeLibraryBlobUploadSyncPort(),
                            ),
                            shareMediaPort,
                        ),
                    clock = com.browntowndev.enclave.domain.util.SystemClock(),
                ),
            errorHandler = errorHandler,
        )
    private val repository = FakeStudioPort()
    private val libraryItemPort = com.browntowndev.enclave.core.testing.FakeLibraryItemPort()
    private val previewPort = com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort()
    private val documentFolderPort = com.browntowndev.enclave.core.testing.FakeLibraryFolderPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private val sharedMedia = mutableListOf<Pair<List<String>, String>>()
    private val shareMediaPort =
        object : ShareMediaPort {
            override fun shareMedia(uris: List<String>, mimeType: String) {
                sharedMedia += uris to mimeType
            }

            override fun shareDocumentBytes(items: List<com.browntowndev.enclave.domain.model.media.ShareDocumentBytesInput>) = Unit
        }
    private val defaultModelRepository = com.browntowndev.enclave.core.testing.FakeDefaultModelPort()

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun documentsStateMergesIntoUiState() = kotlinx.coroutines.test.runTest {
        libraryItemPort.seed(
            com.browntowndev.enclave.domain.model.library.LibraryItem(
                id = "doc-1",
                title = "Plan",
                mimeType = "application/pdf",
                segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                createdAt = 1L,
                modifiedAt = 1L,
                provenance =
                    com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                        sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.DOCGEN,
                    ),
            ),
        )
        val viewModel = libraryViewModel()

        val state =
            viewModel.uiState.first { uiState ->
                !uiState.documents.isLoading && uiState.documents.items.any { it.id == "doc-1" }
            }

        org.junit.jupiter.api.Assertions.assertEquals(listOf("doc-1"), state.documents.items.map { it.id })
    }

    @Test
    fun `ui state exposes existing media in default album`() =
        runTest {
            repository.emitMedia(
                listOf(
                    studioMediaAsset(id = "asset-1"),
                    studioMediaAsset(id = "asset-2"),
                ),
            )
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                val state = awaitItem()
                val defaultAlbum = state.albums.single()

                assertEquals(DEFAULT_GALLERY_ALBUM_ID, defaultAlbum.id)
                assertEquals("Default Album", defaultAlbum.name)
                assertEquals(2, defaultAlbum.itemCount)
                assertEquals(listOf("asset-1", "asset-2"), defaultAlbum.items.map { it.id })
            }
        }

    @Test
    fun `add album trims name and appends empty album`() =
        runTest {
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                assertEquals(listOf("Default Album"), awaitItem().albums.map { it.name })

                viewModel.addAlbum("  Moodboards  ")

                val state = awaitItem()
                assertEquals(listOf("Default Album", "Moodboards"), state.albums.map { it.name })
                assertEquals(0, state.albums.last().itemCount)
            }
        }

    @Test
    fun `add album ignores blank names`() =
        runTest {
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                val initialState = awaitItem()

                viewModel.addAlbum("   ")

                expectNoEvents()
                assertEquals(listOf("Default Album"), initialState.albums.map { it.name })
            }
        }

    @Test
    fun `rename album updates album name`() =
        runTest {
            val viewModel = libraryViewModel()
            viewModel.addAlbum("Old Name")

            viewModel.uiState.test {
                val stateWithAlbum = awaitItem()
                val albumId = stateWithAlbum.albums.last().id

                viewModel.renameAlbum(albumId, "New Name")

                val updatedState = awaitItem()
                assertEquals("New Name", updatedState.albums.last().name)
            }
        }

    @Test
    fun `rename album ignores blank names`() =
        runTest {
            val viewModel = libraryViewModel()
            viewModel.addAlbum("Old Name")

            viewModel.uiState.test {
                val stateWithAlbum = awaitItem()
                val albumId = stateWithAlbum.albums.last().id

                viewModel.renameAlbum(albumId, "   ")

                expectNoEvents()
                assertEquals("Old Name", stateWithAlbum.albums.last().name)
            }
        }

    @Test
    fun `deleteMedia removes specified items`() =
        runTest {
            repository.emitMedia(
                listOf(
                    studioMediaAsset(id = "asset-1"),
                    studioMediaAsset(id = "asset-2"),
                    studioMediaAsset(id = "asset-3"),
                ),
            )
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                assertEquals(3, awaitItem().albums.single().itemCount)

                viewModel.deleteMedia(setOf("asset-1", "asset-3"))

                val nextState = awaitItem()
                assertEquals(1, nextState.albums.single().itemCount)
                assertEquals(
                    "asset-2",
                    nextState.albums
                        .single()
                        .items
                        .single()
                        .id,
                )
            }
        }

    @Test
    fun `deleteAlbums removes specified albums`() =
        runTest {
            val viewModel = libraryViewModel()
            viewModel.addAlbum("Album 1")
            viewModel.addAlbum("Album 2")
            viewModel.addAlbum("Album 3")

            viewModel.uiState.test {
                val initialState = awaitItem()
                val album1Id = initialState.albums.first { it.name == "Album 1" }.id
                val album3Id = initialState.albums.first { it.name == "Album 3" }.id

                viewModel.deleteAlbums(setOf(album1Id, album3Id))

                val nextState = awaitItem()
                val remainingAlbumNames = nextState.albums.map { it.name }
                assertEquals(listOf("Default Album", "Album 2"), remainingAlbumNames)
            }
        }

    @Test
    fun `shareMedia passes correct URIs to ShareMediaPort`() =
        runTest {
            repository.emitMedia(listOf(studioMediaAsset(id = "asset-1")))
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                awaitItem() // Initial
                viewModel.shareMedia(setOf("asset-1"))

                assertEquals(listOf(listOf("content://asset-1") to "*/*"), sharedMedia)
            }
        }

    @Test
    fun `shareSingleMedia passes correct URI and MIME type`() =
        runTest {
            repository.emitMedia(listOf(studioMediaAsset(id = "asset-1")))
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                awaitItem() // Initial
                viewModel.shareSingleMedia("asset-1")

                assertEquals(listOf(listOf("content://asset-1") to "image/*"), sharedMedia)
            }
        }

    @Test
    fun `moveMediaToAlbum moves items to specified album`() =
        runTest {
            repository.emitMedia(
                listOf(
                    studioMediaAsset(id = "asset-1"),
                    studioMediaAsset(id = "asset-2"),
                ),
            )
            val viewModel = libraryViewModel()
            viewModel.addAlbum("Custom Album")

            viewModel.uiState.test {
                val initialState = awaitItem()
                val customAlbumId = initialState.albums.last().id

                viewModel.moveMediaToAlbum(setOf("asset-1"), customAlbumId)

                val updatedState = awaitItem()
                val defaultAlbum = updatedState.albums.first { it.id == DEFAULT_GALLERY_ALBUM_ID }
                val customAlbum = updatedState.albums.first { it.id == customAlbumId }

                assertEquals(1, defaultAlbum.itemCount)
                assertEquals("asset-2", defaultAlbum.items.single().id)

                assertEquals(1, customAlbum.itemCount)
                assertEquals("asset-1", customAlbum.items.single().id)
            }
        }

    @Test
    fun `onMediaItemMeasured updates aspect ratio in ui state`() =
        runTest {
            repository.emitMedia(
                listOf(
                    studioMediaAsset(id = "asset-1"),
                ),
            )
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                val initialState = awaitItem()
                assertEquals(
                    null,
                    initialState.albums
                        .single()
                        .items
                        .single()
                        .aspectRatio,
                )

                viewModel.onMediaItemMeasured("asset-1", 1.5f)

                val updatedState = awaitItem()
                assertEquals(
                    1.5f,
                    updatedState.albums
                        .single()
                        .items
                        .single()
                        .aspectRatio,
                )

                // Note: Turbine expects us to not use expectNoEvents without wait or advanceUntilIdle if coroutines are still running, but we can just test the state change.
            }
        }

    @Test
    fun `add album failure records handler error and leaves albums unchanged`() =
        runTest {
            repository.createAlbumFailure = IllegalStateException("album boom")
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                assertEquals(listOf("Default Album"), awaitItem().albums.map { it.name })

                viewModel.addAlbum("Moodboards")

                expectNoEvents()
                assertEquals(listOf("studio.library.album.create"), errorHandler.handledOperationNames)
                assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
                assertEquals(listOf("studio_library_album_create_failed"), errorHandler.handledMessages)
                assertEquals(listOf(OperationErrorType.HTTP_5XX), errorHandler.handledRequests.map { it.errorType })
            }
        }

    @Test
    fun `add album cancellation emits no handler record`() =
        runTest {
            repository.createAlbumFailure = CancellationException("cancelled")
            val viewModel = libraryViewModel()

            viewModel.addAlbum("Moodboards")
            advanceUntilIdle()

            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `selectSegment switches between MEDIA and DOCUMENTS`() =
        runTest {
            val viewModel = libraryViewModel()

            viewModel.uiState.test {
                assertEquals(LibrarySegmentUi.MEDIA, awaitItem().selectedSegment)

                viewModel.selectSegment(LibrarySegmentUi.DOCUMENTS)
                assertEquals(LibrarySegmentUi.DOCUMENTS, awaitItem().selectedSegment)

                viewModel.selectSegment(LibrarySegmentUi.MEDIA)
                assertEquals(LibrarySegmentUi.MEDIA, awaitItem().selectedSegment)
            }
        }

    private fun studioMediaAsset(id: String): StudioMediaAsset =
        StudioMediaAsset(
            id = id,
            localUri = "content://$id",
            prompt = "prompt",
            mediaType = MediaCapability.IMAGE.name,
            createdAt = 1L,
            albumId = null,
        )
    @Test
    fun `detail open backfills docgen office twin preview lazily`() =
        runTest {
            previewPort.outcome =
                com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome.Asset("file:///preview/docx-1.png")
            libraryItemPort.seed(
                com.browntowndev.enclave.domain.model.library.LibraryItem(
                    id = "docx-1",
                    title = "Contract",
                    mimeType = MimeType.WORD.value,
                    segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    provenance =
                        com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                            sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.DOCGEN,
                        ),
                    localUri = "file:///contract.docx",
                    documentJson = "{\"title\":\"Contract\"}",
                ),
            )

            val viewModel = libraryViewModel()
            viewModel.loadDetailPreview("docx-1")

            assertEquals(1, previewPort.requests.size)
            assertEquals("docx-1", previewPort.requests.single().item.id)
            val detailState = viewModel.uiState.first { it.detailPreview != null }
            assertEquals("file:///preview/docx-1.png", detailState.detailPreview?.previewUri)
        }

    @Test
    fun `detail open does not generate preview for office item without document json`() =
        runTest {
            libraryItemPort.seed(
                com.browntowndev.enclave.domain.model.library.LibraryItem(
                    id = "docx-2",
                    title = "Imported",
                    mimeType = MimeType.WORD.value,
                    segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    provenance =
                        com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                            sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.CAC,
                        ),
                    localUri = "file:///imported.docx",
                ),
            )

            libraryViewModel().loadDetailPreview("docx-2")

            assertTrue(previewPort.requests.isEmpty())
        }

    @Test
    fun `detail open skips backfill when preview exists or item is not docgen office`() =
        runTest {
            libraryItemPort.seed(
                com.browntowndev.enclave.domain.model.library.LibraryItem(
                    id = "docx-ready",
                    title = "Ready",
                    mimeType = MimeType.WORD.value,
                    segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    provenance =
                        com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                            sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.DOCGEN,
                        ),
                    localUri = "file:///ready.docx",
                    previewUri = "file:///preview/library_preview_v2_docx-ready.png",
                    documentJson = "{}",
                ),
                com.browntowndev.enclave.domain.model.library.LibraryItem(
                    id = "pdf-docgen",
                    title = "Report",
                    mimeType = MimeType.PDF.value,
                    segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    provenance =
                        com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                            sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.DOCGEN,
                        ),
                    localUri = "file:///report.pdf",
                    documentJson = "{}",
                ),
                com.browntowndev.enclave.domain.model.library.LibraryItem(
                    id = "docx-blank",
                    title = "Blank",
                    mimeType = MimeType.WORD.value,
                    segment = com.browntowndev.enclave.domain.model.library.LibrarySegment.DOCUMENTS,
                    createdAt = 1_000L,
                    modifiedAt = 1_000L,
                    provenance =
                        com.browntowndev.enclave.domain.model.library.LibraryProvenance(
                            sourceKind = com.browntowndev.enclave.domain.model.library.LibrarySourceKind.DOCGEN,
                        ),
                    localUri = "file:///blank.docx",
                    documentJson = "   ",
                ),
            )
            val viewModel = libraryViewModel()

            viewModel.loadDetailPreview("docx-ready")
            viewModel.loadDetailPreview("pdf-docgen")
            viewModel.loadDetailPreview("docx-blank")

            assertTrue(previewPort.requests.isEmpty())
        }

}

private class FakeStudioPort : StudioPort {
    private val media = MutableStateFlow<List<StudioMediaAsset>>(emptyList())
    private val albums = MutableStateFlow<List<StudioAlbumAsset>>(emptyList())
    private var nextAlbumId = 1L

    override fun observeAllMedia(): Flow<List<StudioMediaAsset>> = media

    override fun observeAllAlbums(): Flow<List<StudioAlbumAsset>> = albums

    fun emitMedia(items: List<StudioMediaAsset>) {
        media.value = items
    }

    override suspend fun saveMedia(
        localUri: String,
        prompt: String,
        mediaType: String,
        albumId: String?,
        createdAt: Long?,
    ): StudioMediaAsset =
        StudioMediaAsset(
            id = "1",
            localUri = localUri,
            prompt = prompt,
            mediaType = mediaType,
            createdAt = createdAt ?: 1L,
            albumId = albumId,
        )

    override suspend fun saveMedia(
        bytes: ByteArray,
        prompt: String,
        mediaType: String,
        albumId: String?,
        createdAt: Long?,
    ): StudioMediaAsset =
        StudioMediaAsset(
            id = "1",
            localUri = "bytes",
            prompt = prompt,
            mediaType = mediaType,
            createdAt = createdAt ?: 1L,
            albumId = albumId,
        )

    override suspend fun updateMedia(asset: StudioMediaAsset) {
        media.value =
            media.value.map {
                if (it.id == asset.id) asset else it
            }
    }

    override suspend fun promoteEphemeralMedia(
        id: String,
        albumId: String?,
    ): StudioMediaAsset {
        val asset =
            StudioMediaAsset(
                id = "perm-$id",
                localUri = "files://$id",
                prompt = "p",
                mediaType = "IMAGE",
                createdAt = 1L,
                albumId = albumId,
            )
        media.value = media.value + asset
        return asset
    }

    override suspend fun cacheEphemeralMedia(
        bytes: ByteArray,
        mediaType: String,
    ): String = ""

    override suspend fun clearEphemeralCache() = Unit

    override suspend fun deleteMedia(id: String) {
        media.value = media.value.filter { it.id != id }
    }

    override suspend fun deleteAllMedia() {
        media.value = emptyList()
    }

    override suspend fun getMediaById(id: String): StudioMediaAsset? = media.value.firstOrNull { it.id == id }

    override fun observeEphemeralMedia(): Flow<List<StudioMediaAsset>> = flowOf(emptyList())

    override fun observeGenerationError(): Flow<String?> = flowOf(null)

    override fun observeGenerationProgress(): Flow<com.browntowndev.enclave.domain.model.media.ImageGenerationProgress?> = flowOf(null)

    override fun observeActiveGeneration(): Flow<com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration?> = flowOf(null)

    override suspend fun reportGenerationError(message: String?) {}

    override suspend fun clearGenerationError() {}

    override fun reportGenerationProgress(progress: com.browntowndev.enclave.domain.model.media.ImageGenerationProgress?) {}

    override fun clearGenerationProgress() {}

    override fun reportActiveGeneration(
        generation: com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration,
    ): Boolean = true

    override fun hasActiveGeneration(): Boolean = false

    override fun clearActiveGeneration() {}

    override fun clearActiveGenerationIfOwned(generationId: String): Boolean = true

    override fun clearGenerationProgressIfOwned(generationId: String): Boolean = true

    override suspend fun reconcilePersistedActiveGeneration() = Unit

    override suspend fun addEphemeralMedia(asset: StudioMediaAsset) {}

    override suspend fun updateEphemeralMedia(asset: StudioMediaAsset) {}

    override suspend fun removeEphemeralMedia(id: String) {}

    var createAlbumFailure: Throwable? = null

    override suspend fun createAlbum(name: String): String {
        createAlbumFailure?.let { throw it }
        val id = nextAlbumId++.toString()
        albums.value = albums.value + StudioAlbumAsset(id = id, name = name)
        return id
    }

    override suspend fun renameAlbum(
        id: String,
        name: String,
    ) {
        albums.value =
            albums.value.map {
                if (it.id == id) it.copy(name = name) else it
            }
    }

    override suspend fun deleteAlbum(id: String) {
        albums.value = albums.value.filter { it.id != id }
    }

    override suspend fun moveMediaToAlbum(
        mediaIds: List<String>,
        albumId: String,
    ) {
        media.value =
            media.value.map {
                if (it.id in mediaIds) it.copy(albumId = albumId) else it
            }
    }

    override suspend fun readMediaBytes(localUri: String): ByteArray? = null

}
