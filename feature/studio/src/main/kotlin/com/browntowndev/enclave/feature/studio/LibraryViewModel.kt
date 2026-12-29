package com.browntowndev.enclave.feature.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.application.port.repository.LibraryPreviewOutcome
import com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase
import com.browntowndev.enclave.application.usecase.studio.CreateStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.DeleteStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.DeleteStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.MoveStudioMediaToAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveDefaultModelAssignmentsUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioAlbumsUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.RenameStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.library.LibraryItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val albumDeps: LibraryAlbumDeps,
        private val mediaDeps: LibraryMediaDeps,
        private val documentDeps: LibraryDocumentsDeps,
        private val documentFolderActions: LibraryDocumentFolderActions,
        private val documentItemActions: LibraryDocumentItemActions,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val observeStudioAlbums: ObserveStudioAlbumsUseCase
            get() = albumDeps.observeStudioAlbums
        private val observeStudioMedia: ObserveStudioMediaUseCase
            get() = albumDeps.observeStudioMedia
        private val shareStudioMedia: ShareStudioMediaUseCase
            get() = albumDeps.shareStudioMedia
        private val observeDefaultModelAssignments: ObserveDefaultModelAssignmentsUseCase
            get() = albumDeps.observeDefaultModelAssignments
        private val createStudioAlbum: CreateStudioAlbumUseCase
            get() = albumDeps.createStudioAlbum
        private val renameStudioAlbum: RenameStudioAlbumUseCase
            get() = mediaDeps.renameStudioAlbum
        private val deleteStudioMedia: DeleteStudioMediaUseCase
            get() = mediaDeps.deleteStudioMedia
        private val deleteStudioAlbum: DeleteStudioAlbumUseCase
            get() = mediaDeps.deleteStudioAlbum
        private val moveStudioMediaToAlbum: MoveStudioMediaToAlbumUseCase
            get() = mediaDeps.moveStudioMediaToAlbum
        private val getLibraryItemById: GetLibraryItemByIdUseCase
            get() = albumDeps.getLibraryItemById
        private val generateLibraryPreview: GenerateLibraryPreviewUseCase
            get() = mediaDeps.generateLibraryPreview
        /** Documents segment owner (ENC-1086); its state merges into [uiState]. */
        val documentsController: LibraryDocumentsController =
            LibraryDocumentsController(
                scope = viewModelScope,
                deps = documentDeps,
                folderActions = documentFolderActions,
                itemActions = documentItemActions,
                errorHandler = errorHandler,
            )
        private val detailPreviewFlow = MutableStateFlow<LibraryDocumentPreviewUi?>(null)
        private var detailPreviewJob: Job? = null
        private val userAlbums = observeStudioAlbums()
        private val itemAspectRatios = MutableStateFlow<Map<String, Float>>(emptyMap())
        private val selectedSegmentFlow = MutableStateFlow(LibrarySegmentUi.MEDIA)

        private val mediaItems =
            observeStudioMedia().map { assets ->
                assets.map { asset -> asset.toUi() }
            }

        private val hasImageToVideoModelFlow =
            observeDefaultModelAssignments()
                .map { assignments ->
                    assignments.any { assignment ->
                        assignment.modelType == ModelType.IMAGE_TO_VIDEO && assignment.mediaProviderId != null
                    }
                }.distinctUntilChanged()

        val uiState: StateFlow<LibraryUiState> =
            combine(
                combine(
                    selectedSegmentFlow,
                    mediaItems,
                    userAlbums,
                    itemAspectRatios,
                    hasImageToVideoModelFlow,
                ) { selectedSegment, media, albums, ratios, hasImageToVideoModel ->
                    LibraryUiState(
                        selectedSegment = selectedSegment,
                        albums =
                            buildLibraryAlbums(
                                albums = albums.map { LibraryAlbumDraft(id = it.id, name = it.name) },
                                media = media.map { it.copy(aspectRatio = ratios[it.id]) },
                                defaultAlbumId = DEFAULT_GALLERY_ALBUM_ID,
                            ),
                        isLoading = false,
                        hasImageToVideoModel = hasImageToVideoModel,
                    )
                },
                detailPreviewFlow,
            ) { state, detailPreview -> state.copy(detailPreview = detailPreview) }
                .combine(documentsController.state) { state, documents ->
                    state.copy(documents = documents)
                }
                .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue =
                    LibraryUiState(
                        selectedSegment = LibrarySegmentUi.MEDIA,
                        albums =
                            listOf(
                                LibraryAlbumUi(
                                    id = DEFAULT_GALLERY_ALBUM_ID,
                                    name = DEFAULT_ALBUM_NAME,
                                    items = emptyList(),
                                ),
                            ),
                        isLoading = true,
                    ),
            )

        /** Loads the static document preview for a chat deep-link (ENC-1089). */
        fun loadDetailPreview(itemId: String) {
            detailPreviewJob?.cancel()
            detailPreviewJob =
                viewModelScope.launch {
                    val item =
                        try {
                            getLibraryItemById(itemId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    if (item == null) {
                        detailPreviewFlow.value = null
                        return@launch
                    }
                    // Tile state first (ENC-1278): a slow backfill render
                    // never blocks the first preview the user sees.
                    detailPreviewFlow.value = item.toDocumentPreviewUi()
                    detailPreviewFlow.value = item.withPreviewBackfill(generateLibraryPreview).toDocumentPreviewUi()
                }
        }

        fun selectSegment(segment: LibrarySegmentUi) {
            selectedSegmentFlow.value = segment
        }

        fun addAlbum(name: String) {
            val trimmedName = name.trim()
            if (trimmedName.isEmpty()) {
                return
            }

            launchHandled(errorHandler, "studio.library.album.create", "studio_library_album_create_failed") {
                createStudioAlbum(trimmedName)
            }
        }

        fun renameAlbum(
            albumId: String,
            newName: String,
        ) {
            val trimmedName = newName.trim()
            if (trimmedName.isEmpty()) {
                return
            }
            launchHandled(errorHandler, "studio.library.album.rename", "studio_library_album_rename_failed") {
                renameStudioAlbum(albumId, trimmedName)
            }
        }

        fun deleteMedia(mediaIds: Set<String>) {
            launchHandled(errorHandler, "studio.library.media.delete", "studio_library_media_delete_failed") {
                mediaIds.forEach { id ->
                    deleteStudioMedia(id)
                }
            }
        }

        fun deleteAlbums(albumIds: Set<String>) {
            launchHandled(errorHandler, "studio.library.album.delete", "studio_library_album_delete_failed") {
                albumIds.forEach { id ->
                    deleteStudioAlbum(id)
                }
            }
        }

        fun shareMedia(mediaIds: Set<String>) {
            launchHandled(errorHandler, "studio.library.media.share", "studio_library_media_share_failed") {
                val uris = mutableListOf<String>()
                val mediaList = uiState.value.albums.flatMap { it.items }

                mediaIds.forEach { id ->
                    val asset = mediaList.find { it.id == id }
                    if (asset != null) {
                        uris.add(asset.localUri)
                    }
                }

                if (uris.isNotEmpty()) {
                    shareStudioMedia(uris, "*/*")
                }
            }
        }

        fun shareSingleMedia(mediaId: String) {
            launchHandled(errorHandler, "studio.library.media.shareSingle", "studio_library_media_share_single_failed") {
                val asset =
                    uiState.value.albums
                        .flatMap { it.items }
                        .find { it.id == mediaId }
                if (asset != null) {
                    val mimeType =
                        when (asset.mediaType) {
                            AlbumMediaTypeUi.IMAGE -> "image/*"
                            AlbumMediaTypeUi.VIDEO -> "video/*"
                            AlbumMediaTypeUi.MUSIC -> "audio/*"
                        }
                    shareStudioMedia(listOf(asset.localUri), mimeType)
                }
            }
        }

        fun moveMediaToAlbum(
            mediaIds: Set<String>,
            targetAlbumId: String,
        ) {
            launchHandled(errorHandler, "studio.library.media.move", "studio_library_media_move_failed") {
                moveStudioMediaToAlbum(mediaIds.toList(), targetAlbumId)
            }
        }

        fun onMediaItemMeasured(
            id: String,
            aspectRatio: Float,
        ) {
            if (itemAspectRatios.value[id] == aspectRatio) return
            itemAspectRatios.update { currentRatios ->
                currentRatios + (id to aspectRatio)
            }
        }
    }

/**
 * Returns [this] with the lazily backfilled preview applied (ENC-1278).
 * Failures keep the snapshot item so the tile state stays authoritative.
 */
internal suspend fun LibraryItem.withPreviewBackfill(
    generateLibraryPreview: GenerateLibraryPreviewUseCase,
): LibraryItem {
    if (!generateLibraryPreview.needsPreviewBackfill(this)) return this
    return try {
        when (val outcome = generateLibraryPreview(this)) {
            is LibraryPreviewOutcome.Asset -> copy(previewUri = outcome.previewUri)
            is LibraryPreviewOutcome.TextExcerpt -> copy(extractedText = outcome.excerpt)
            LibraryPreviewOutcome.TypeTile -> this
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        this
    }
}
