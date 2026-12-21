package com.browntowndev.enclave.app.tts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackControllerPort
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import com.browntowndev.enclave.application.port.media.toPlaybackRequest
import com.browntowndev.enclave.application.usecase.security.GetApiKeyUseCase
import com.browntowndev.enclave.application.usecase.media.TtsPlaybackRegistryUseCase
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ExecutionException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-level implementation of [TtsPlaybackControllerPort] that drives Media3 playback.
 *
 * This controller:
 * 1. Resolves the assigned TTS provider and API key
 * 2. Registers the request in the [TtsPlaybackRegistryUseCase]
 * 3. Starts the [TtsPlaybackService] with the request ID
 * 4. ExoPlayer reads the audio via [TtsDataSource] which resolves the URI
 * 5. Emits playback status through a [Flow]
 *
 * The ViewModel calls [play] which returns a [Flow] of [TtsPlaybackStatus],
 * and [stop] to cancel playback.
 */
@Singleton
class TtsPlaybackController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val resolveAssignedModelSelectionUseCase: ResolveAssignedModelSelectionUseCase,
        private val getApiKeyUseCase: GetApiKeyUseCase,
        private val ttsPlaybackRegistryUseCase: TtsPlaybackRegistryUseCase,
        private val logger: LoggingPort,
    ) : TtsPlaybackControllerPort {
        private val statusFlow = MutableStateFlow<TtsPlaybackStatus>(TtsPlaybackStatus.Initializing)
        // ENC-780: sanctioned per the rule's contract record - singleton playback controller owns its scope for its lifetime.
        private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private var currentRequestId: String? = null
        private var playbackJob: Job? = null
        private var statusJob: Job? = null
        private var mediaControllerFuture: ListenableFuture<MediaController>? = null
        private var mediaController: MediaController? = null

        override fun play(text: String): Flow<TtsPlaybackStatus> {
            // Cancel any existing playback before publishing the state for the new request.
            stopPlayback(emitStopped = false)
            statusFlow.value = TtsPlaybackStatus.Initializing

            playbackJob =
                controllerScope.launch {
                    try {
                        val selection = resolveAssignedModelSelectionUseCase(ModelType.TTS)
                        if (selection == null) {
                            statusFlow.value = TtsPlaybackStatus.Error("No TTS provider assigned.")
                            return@launch
                        }

                        val ttsAsset = selection.ttsAsset
                        if (ttsAsset == null) {
                            statusFlow.value = TtsPlaybackStatus.Error("Assigned TTS model selection is invalid.")
                            return@launch
                        }

                        // Provided TTS (ENC-1158) has no user credential:
                        // the server holds the upstream key.
                        val apiKey =
                            if (ProvidedTtsAsset.isProvidedTts(ttsAsset)) {
                                ""
                            } else {
                                getApiKeyUseCase.getApiKey(ttsAsset.credentialAlias)
                            }
                        if (apiKey == null) {
                            statusFlow.value = TtsPlaybackStatus.Error("API key not found for TTS provider: ${ttsAsset.displayName}")
                            return@launch
                        }

                        val requestId = UUID.randomUUID().toString()
                        val request =
                            ttsAsset.toPlaybackRequest(
                                requestId = requestId,
                                text = text,
                            )

                        ttsPlaybackRegistryUseCase.register(request)
                        currentRequestId = requestId
                        observePlaybackStatus(requestId)

                        // Start the Media3 playback service
                        withContext(Dispatchers.Main) {
                            startPlaybackService(requestId)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.error(TAG, "TTS playback error: ${e.message}", e)
                        statusFlow.value = TtsPlaybackStatus.Error(e.message ?: "Unknown error", e)
                    }
                }

            return statusFlow.asStateFlow()
        }

        override fun stop() {
            stopPlayback(emitStopped = true)
        }

        override fun pause() {
            if (currentRequestId == null) return
            withMediaController { it.pause() }
        }

        override fun resume() {
            if (currentRequestId == null) return
            withMediaController { it.play() }
        }

        private fun stopPlayback(emitStopped: Boolean) {
            playbackJob?.cancel()
            playbackJob = null
            statusJob?.cancel()
            statusJob = null

            currentRequestId?.let { requestId ->
                ttsPlaybackRegistryUseCase.publishStatus(requestId, TtsPlaybackStatus.Stopped)
                ttsPlaybackRegistryUseCase.remove(requestId)
            }
            currentRequestId = null
            stopPlaybackService()

            if (emitStopped) {
                statusFlow.value = TtsPlaybackStatus.Stopped
            }
        }

        private fun observePlaybackStatus(requestId: String) {
            statusJob?.cancel()
            val flow = ttsPlaybackRegistryUseCase.observeStatus(requestId)
            statusJob =
                if (flow == null) {
                    null
                } else {
                    controllerScope.launch {
                        flow.collect { status ->
                            statusFlow.value = status
                            if (status.isTerminal()) {
                                currentRequestId = null
                                statusJob?.cancel()
                                statusJob = null
                            }
                        }
                    }
                }
        }

        private fun startPlaybackService(requestId: String) {
            // Plain explicit start only creates the service. Playback itself
            // travels over the trusted MediaSession connection below, because
            // the exported service ignores intent actions.
            context.startForegroundService(Intent(context, TtsPlaybackService::class.java))
            withMediaController { controller ->
                val args = Bundle().apply { putString(TtsPlaybackService.EXTRA_REQUEST_ID, requestId) }
                controller.sendCustomCommand(TtsPlaybackService.COMMAND_PLAY_REQUEST, args)
            }
        }

        private fun withMediaController(onConnected: (MediaController) -> Unit) {
            mediaController?.let {
                onConnected(it)
                return
            }
            val future =
                mediaControllerFuture ?: MediaController
                    .Builder(
                        context,
                        SessionToken(context, ComponentName(context, TtsPlaybackService::class.java)),
                    ).buildAsync()
                    .also { mediaControllerFuture = it }
            future.addListener(
                {
                    runCatching { future.get() }
                        .onSuccess { connected ->
                            mediaController = connected
                            onConnected(connected)
                        }.onFailure { error ->
                            onMediaControllerConnectionFailed(error)
                        }
                },
                ContextCompat.getMainExecutor(context),
            )
        }

        /**
         * Connection failure after [startPlaybackService] promised a
         * foreground service: stop the service so it is not orphaned past
         * the Android 12+ foreground-start deadline, and reset playback
         * state via [stopPlayback] (same cleanup as [stop]).
         */
        internal fun onMediaControllerConnectionFailed(error: Throwable) {
            val cause = (error as? ExecutionException)?.cause ?: error
            if (cause is CancellationException) {
                logger.debug(TAG, "TTS media controller connection cancelled")
                return
            }
            logger.error(TAG, "TTS media controller connection failed: ${cause.message}", cause)
            stopPlayback(emitStopped = true)
        }

        private fun stopPlaybackService() {
            mediaController?.release()
            mediaController = null
            mediaControllerFuture?.let { MediaController.releaseFuture(it) }
            mediaControllerFuture = null
            val intent = Intent(context, TtsPlaybackService::class.java)
            context.stopService(intent)
        }

        private fun TtsPlaybackStatus.isTerminal(): Boolean =
            this is TtsPlaybackStatus.Completed ||
                this is TtsPlaybackStatus.Error ||
                this is TtsPlaybackStatus.Stopped

        companion object {
            private const val TAG = "TtsPlaybackCtrl"
        }
    }
