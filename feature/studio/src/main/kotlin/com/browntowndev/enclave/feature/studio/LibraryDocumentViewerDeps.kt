package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.library.GetLibraryItemByIdUseCase
import com.browntowndev.enclave.application.usecase.library.GetLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.ReadLibraryItemBytesUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryItemPdfPageUseCase
import com.browntowndev.enclave.application.usecase.library.RenderLibraryOfficeDocumentUseCase
import com.browntowndev.enclave.application.usecase.library.SaveLibraryItemInteractiveStateUseCase
import com.browntowndev.enclave.application.usecase.library.SetLibraryItemPinnedToHistoryUseCase
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import javax.inject.Inject

/**
 * Item-loading use cases for [LibraryDocumentViewerViewModel].
 * Grouped so the ViewModel stays under the constructor-parameter threshold
 * (ENC-943; same pattern as LibraryAlbumDeps).
 */
class LibraryDocumentViewerItemDeps
    @Inject
    constructor(
        val getLibraryItemById: GetLibraryItemByIdUseCase,
        val readLibraryItemBytes: ReadLibraryItemBytesUseCase,
        val renderPdfPage: RenderLibraryItemPdfPageUseCase,
        val renderOfficeDocument: RenderLibraryOfficeDocumentUseCase,
        val shareStudioMedia: ShareStudioMediaUseCase,
        val telemetry: Telemetry,
    )

/** State and pin use cases for [LibraryDocumentViewerViewModel] (ENC-943 grouping). */
class LibraryDocumentViewerStateDeps
    @Inject
    constructor(
        val getInteractiveState: GetLibraryItemInteractiveStateUseCase,
        val saveInteractiveState: SaveLibraryItemInteractiveStateUseCase,
        val setPinnedToHistory: SetLibraryItemPinnedToHistoryUseCase,
    )
