package com.browntowndev.enclave.feature.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.media.SaveMediaToGalleryUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class FullscreenMediaSaveViewModel
    @Inject
    constructor(
        private val saveMediaToGalleryUseCase: SaveMediaToGalleryUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val _saveFeedback = Channel<String>(Channel.BUFFERED)
        val saveFeedback: Flow<String> = _saveFeedback.receiveAsFlow()

        fun saveToGallery(asset: StudioMediaUi) {
            viewModelScope.launch {
                saveMediaToGalleryUseCase(asset.effectiveLocalUri(), asset.mediaType)
                    .onSuccess { _saveFeedback.trySend(SAVE_SUCCESS_MESSAGE) }
                    .onFailure { error ->
                        errorHandler.handleError(
                            ViewModelErrorRequest(
                                operationName = "studio.media.save",
                                classification = FailureClassification.EXPECTED,
                                userMessage = SAVE_FAILURE_MESSAGE,
                                cause = error,
                                devMessage = error.message,
                            ),
                        )
                        _saveFeedback.trySend(SAVE_FAILURE_MESSAGE)
                    }
            }
        }

        internal companion object {
            const val SAVE_SUCCESS_MESSAGE = "Saved to your device"
            const val SAVE_FAILURE_MESSAGE = "Could not save media"
        }
    }
