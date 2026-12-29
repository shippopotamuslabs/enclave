package com.browntowndev.enclave.feature.studio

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
import javax.inject.Inject
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Album/media observation and sharing use cases for [LibraryViewModel].
 * Grouped so the ViewModel stays under the constructor-parameter threshold
 * (ENC-943; same pattern as StudioSessionInputs).
 */
class LibraryAlbumDeps
    @Inject
    constructor(
        val observeStudioAlbums: ObserveStudioAlbumsUseCase,
        val observeStudioMedia: ObserveStudioMediaUseCase,
        val shareStudioMedia: ShareStudioMediaUseCase,
        val observeDefaultModelAssignments: ObserveDefaultModelAssignmentsUseCase,
        val createStudioAlbum: CreateStudioAlbumUseCase,
        val getLibraryItemById: GetLibraryItemByIdUseCase,
    )

/** Album mutation use cases for [LibraryViewModel] (ENC-943 grouping). */
class LibraryMediaDeps
    @Inject
    constructor(
        val renameStudioAlbum: RenameStudioAlbumUseCase,
        val deleteStudioMedia: DeleteStudioMediaUseCase,
        val deleteStudioAlbum: DeleteStudioAlbumUseCase,
        val moveStudioMediaToAlbum: MoveStudioMediaToAlbumUseCase,
        val generateLibraryPreview: GenerateLibraryPreviewUseCase,
    )

/** Runs [block] in the ViewModel scope, routing failures to the studio error handler. */
internal fun ViewModel.launchHandled(
    errorHandler: ViewModelErrorHandler,
    operationName: String,
    devMessage: String,
    block: suspend () -> Unit,
) {
    viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleStudioFailure(
                operationName = operationName,
                userMessage = "",
                cause = e,
                devMessage = devMessage,
            )
        }
    }
}

/** Runs [block] in this scope, routing failures to the studio error handler. */
internal fun kotlinx.coroutines.CoroutineScope.launchHandled(
    errorHandler: ViewModelErrorHandler,
    operationName: String,
    userMessage: String,
    devSubject: String,
    block: suspend () -> Unit,
) {
    launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleStudioFailure(
                operationName = operationName,
                userMessage = userMessage,
                cause = e,
                devMessage = "$operationName failed for $devSubject",
            )
        }
    }
}
