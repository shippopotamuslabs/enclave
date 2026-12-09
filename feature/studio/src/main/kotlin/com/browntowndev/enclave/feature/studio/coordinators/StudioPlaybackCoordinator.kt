package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import com.browntowndev.enclave.application.usecase.media.StudioTtsPlaybackUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

class StudioPlaybackCoordinator
    @Inject
    constructor(
        private val studioTtsPlaybackUseCase: StudioTtsPlaybackUseCase,
    ) {
        private val _isPlayingTts = MutableStateFlow(false)
        val isPlayingTts: StateFlow<Boolean> = _isPlayingTts.asStateFlow()

        private var streamingTtsJob: Job? = null

        fun onPlayTts(
            text: String,
            scope: CoroutineScope,
            hasTtsProviderAssigned: suspend () -> Boolean,
        ) {
            scope.launch {
                if (!hasTtsProviderAssigned()) return@launch

                streamingTtsJob?.cancel()
                streamingTtsJob = null
                studioTtsPlaybackUseCase.stop()

                streamingTtsJob =
                    scope.launch {
                        studioTtsPlaybackUseCase(text)
                            .collect { status ->
                                when (status) {
                                    is TtsPlaybackStatus.Playing -> {
                                        _isPlayingTts.value = true
                                    }
                                    is TtsPlaybackStatus.Completed,
                                    is TtsPlaybackStatus.Error,
                                    is TtsPlaybackStatus.Stopped,
                                    -> {
                                        _isPlayingTts.value = false
                                        streamingTtsJob = null
                                    }
                                    else -> Unit
                                }
                            }
                    }
            }
        }

        fun onStopTts() {
            streamingTtsJob?.cancel()
            streamingTtsJob = null
            studioTtsPlaybackUseCase.stop()
            _isPlayingTts.value = false
        }

        fun onCleared() {
            streamingTtsJob?.cancel()
            studioTtsPlaybackUseCase.stop()
        }
    }
