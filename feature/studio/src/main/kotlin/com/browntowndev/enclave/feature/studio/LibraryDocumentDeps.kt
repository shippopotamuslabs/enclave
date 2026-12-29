package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.CreateLibraryFolderUseCase
import com.browntowndev.enclave.application.usecase.library.DeleteLibraryFolderUseCase
import com.browntowndev.enclave.application.usecase.library.DeleteLibraryItemsUseCase
import com.browntowndev.enclave.application.usecase.library.MoveLibraryItemsToFolderUseCase
import com.browntowndev.enclave.application.usecase.library.ObserveLibraryFoldersUseCase
import com.browntowndev.enclave.application.usecase.library.ObserveLibraryItemsUseCase
import com.browntowndev.enclave.application.usecase.library.ShareLibraryDocumentsUseCase
import com.browntowndev.enclave.application.usecase.library.RecordLibraryItemOpenedUseCase
import com.browntowndev.enclave.application.usecase.library.RenameLibraryFolderUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedUseCase
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject

/**
 * Documents observation and folder use cases for the segment controller.
 * Grouped so the ViewModel stays under the constructor-parameter threshold
 * (ENC-943; same pattern as [LibraryAlbumDeps]).
 */
class LibraryDocumentDeps
    @Inject
    constructor(
        val observeLibraryItems: ObserveLibraryItemsUseCase,
        val observeLibraryFolders: ObserveLibraryFoldersUseCase,
        val createLibraryFolder: CreateLibraryFolderUseCase,
        val renameLibraryFolder: RenameLibraryFolderUseCase,
        val deleteLibraryFolder: DeleteLibraryFolderUseCase,
        val moveLibraryItemsToFolder: MoveLibraryItemsToFolderUseCase,
    )

/** Documents mutation use cases for the segment controller (ENC-943 grouping). */
class LibraryDocumentActionDeps
    @Inject
    constructor(
        val setLibraryItemPinned: SetLibraryItemPinnedUseCase,
        val deleteLibraryItems: DeleteLibraryItemsUseCase,
        val recordLibraryItemOpened: RecordLibraryItemOpenedUseCase,
        val shareLibraryDocuments: ShareLibraryDocumentsUseCase,
        val clock: Clock,
    )
