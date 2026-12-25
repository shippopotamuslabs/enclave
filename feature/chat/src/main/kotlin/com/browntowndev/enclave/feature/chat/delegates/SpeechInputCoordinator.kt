package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.media.isActiveCaptureInput
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

/** Pure input controller (ENC-525 classification): owns speech-recognition state and forwards final text to the input coordinator; recognition runs behind ChatUseCases. */
class SpeechInputCoordinator
    @Inject
    constructor(
        private val chatUseCases: ChatUseCases,
        private val errorHandler: ViewModelErrorHandler,
        private val loggingPort: LoggingPort,
    ) {
        private val _speechState = MutableStateFlow<SpeechState>(SpeechState.Idle)
        val speechState: StateFlow<SpeechState> = _speechState.asStateFlow()

        private val _stopSpeechSignal = MutableStateFlow(false)
        private var speechJob: Job? = null
        private var onFinalText: ((String) -> Unit)? = null

        // ENC-1157: last raw transcript + the text actually inserted, so
        // a prompt-mode cleanup can be undone in one tap back to raw.
        private var lastRawText: String? = null
        private var lastFinalText: String? = null

        private val _cloudFallbackUsed = MutableStateFlow(false)

        /** True after a cloud failure fell back to local Whisper (visible fallback). */
        val cloudFallbackUsed: StateFlow<Boolean> = _cloudFallbackUsed.asStateFlow()

        private val _canUndoCleanup = MutableStateFlow(false)

        /** True while the last inserted text carries a cleanup that [undoCleanup] can revert. */
        val canUndoCleanup: StateFlow<Boolean> = _canUndoCleanup.asStateFlow()

        /**
         * Restores the raw transcript when a cleanup changed the
         * inserted text; returns it for the input to adopt, or null
         * when there is nothing to undo. A successful undo is consumed:
         * [canUndoCleanup] clears and a second call returns null.
         */
        fun undoCleanup(): String? {
            val raw = lastRawText
            val applied = lastFinalText
            return if (raw != null && applied != null && raw != applied) {
                lastFinalText = raw
                _canUndoCleanup.value = false
                raw
            } else {
                null
            }
        }

        /** Drops any pending undo (ENC-1157): listening restart/stop, or input sent/cleared. */
        fun clearUndoState() {
            lastRawText = null
            lastFinalText = null
            _canUndoCleanup.value = false
        }

        /**
         * Clears pending undo when the input no longer holds the inserted
         * text (user edit, send/clear, edit-message, restored prompt), so
         * [undoCleanup] cannot resurrect stale raw text over newer input.
         * The dictation insertion itself passes the inserted text through
         * [ChatViewModel]'s input path, which still matches [lastFinalText].
         */
        fun onInputChanged(currentInput: String) {
            if (lastFinalText != null && currentInput != lastFinalText) {
                clearUndoState()
            }
        }

        fun observeResults(onFinalText: (String) -> Unit) {
            this.onFinalText = onFinalText
        }

        private fun deliver(state: SpeechState) {
            when (state) {
                is SpeechState.FinalText -> {
                    lastRawText = state.rawText
                    lastFinalText = state.text
                    _canUndoCleanup.value = state.rawText != state.text
                    _cloudFallbackUsed.value = state.usedLocalFallback
                    onFinalText?.invoke(state.text)
                }
                is SpeechState.Error -> {
                    loggingPort.error(TAG, "Speech recognition error: ${state.message}")
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "chat.speech.recognition",
                            classification = FailureClassification.EXPECTED,
                            userMessage = state.message,
                            cause = Exception(state.message),
                            devMessage = "Speech Recognition Failed",
                        ),
                    )
                }
                else -> Unit
            }
        }

        fun onMicClick(
            scope: CoroutineScope,
            currentInput: String,
        ) {
            val currentState = _speechState.value
            if (currentState.isActiveCaptureInput) {
                _stopSpeechSignal.value = true
                return
            }
            startListening(scope, currentInput)
        }

        fun startListening(
            scope: CoroutineScope,
            currentInput: String,
        ) {
            clearUndoState()
            _cloudFallbackUsed.value = false
            _stopSpeechSignal.value = false
            speechJob?.cancel()
            speechJob =
                chatUseCases
                    .listenToSpeechUseCase(currentInput, _stopSpeechSignal.asStateFlow())
                    .onEach { state ->
                        _speechState.value = state
                        deliver(state)
                    }.catch { cause ->
                        val error = SpeechState.Error(cause.message ?: "Speech transcription failed.")
                        _speechState.value = error
                        deliver(error)
                    }.launchIn(scope)
        }

        fun stopListening() {
            clearUndoState()
            speechJob?.cancel()
            speechJob = null
            _speechState.value = SpeechState.Idle
        }

        private companion object {
            private const val TAG = "SpeechInputCoordinator"
        }
    }
