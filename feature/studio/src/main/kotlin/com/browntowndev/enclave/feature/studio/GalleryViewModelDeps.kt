package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.studio.CreateStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.DeleteStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.DeleteStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.MoveStudioMediaToAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveDefaultModelAssignmentsUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioAlbumsUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.RenameStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import javax.inject.Inject

/**
 * Album/media observation and sharing use cases for [GalleryViewModel].
 * Grouped so the ViewModel stays under the constructor-parameter threshold
 * (ENC-943; same pattern as StudioSessionInputs).
 */
class GalleryAlbumDeps
    @Inject
    constructor(
        val observeStudioAlbums: ObserveStudioAlbumsUseCase,
        val observeStudioMedia: ObserveStudioMediaUseCase,
        val shareStudioMedia: ShareStudioMediaUseCase,
        val observeDefaultModelAssignments: ObserveDefaultModelAssignmentsUseCase,
        val createStudioAlbum: CreateStudioAlbumUseCase,
    )

/** Album mutation use cases for [GalleryViewModel] (ENC-943 grouping). */
class GalleryMediaDeps
    @Inject
    constructor(
        val renameStudioAlbum: RenameStudioAlbumUseCase,
        val deleteStudioMedia: DeleteStudioMediaUseCase,
        val deleteStudioAlbum: DeleteStudioAlbumUseCase,
        val moveStudioMediaToAlbum: MoveStudioMediaToAlbumUseCase,
    )
