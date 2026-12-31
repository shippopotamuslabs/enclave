package com.browntowndev.enclave.app.tts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/**
 * Owns the Media3 [MediaController] connection and the [TtsPlaybackService]
 * lifecycle for [TtsPlaybackController]. The controller supplies the
 * connection-failure handler so it can reset playback state.
 */
internal class TtsMediaControllerConnection(
    private val context: Context,
    private val onConnectionFailed: (Throwable) -> Unit,
) {
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    fun startPlaybackService(requestId: String) {
        // Plain explicit start only creates the service. Playback itself
        // travels over the trusted MediaSession connection below, because
        // the exported service ignores intent actions.
        context.startForegroundService(Intent(context, TtsPlaybackService::class.java))
        withMediaController { controller ->
            val args = Bundle().apply { putString(TtsPlaybackService.EXTRA_REQUEST_ID, requestId) }
            controller.sendCustomCommand(TtsPlaybackService.COMMAND_PLAY_REQUEST, args)
        }
    }

    fun pause() = withMediaController { it.pause() }

    fun resume() = withMediaController { it.play() }

    fun stopPlaybackService() {
        mediaController?.release()
        mediaController = null
        mediaControllerFuture?.let { MediaController.releaseFuture(it) }
        mediaControllerFuture = null
        val intent = Intent(context, TtsPlaybackService::class.java)
        context.stopService(intent)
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
                        onConnectionFailed(error)
                    }
            },
            ContextCompat.getMainExecutor(context),
        )
    }
}
