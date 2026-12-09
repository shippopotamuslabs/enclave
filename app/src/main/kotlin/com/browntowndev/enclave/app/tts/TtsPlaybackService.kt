@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.browntowndev.enclave.app.tts

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import com.browntowndev.enclave.application.usecase.media.PublishTtsPlaybackStatusUseCase
import com.browntowndev.enclave.application.usecase.media.RemoveTtsPlaybackRequestUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveTtsPlaybackRequestUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import java.util.UUID
import javax.inject.Inject

/**
 * A private MediaSessionService that hosts ExoPlayer + MediaSession for TTS playback.
 *
 * This service accepts app/trusted Media3 controllers and uses foregroundServiceType="mediaPlayback"
 * for Android 14+ compliance.
 *
 * The service creates an ExoPlayer with a custom DataSource.Factory that resolves
 * `enclave-tts://play/{requestId}` URIs to the provider's audio stream.
 * Media3 automatically publishes the media notification.
 *
 * The service is started by [TtsPlaybackController] when TTS playback begins.
 * It creates an ExoPlayer instance, sets a MediaItem from the request metadata,
 * and ExoPlayer's custom DataSource reads the audio stream from the provider.
 */
@AndroidEntryPoint
class TtsPlaybackService : MediaSessionService() {
    @Inject lateinit var resolveTtsPlaybackRequestUseCase: ResolveTtsPlaybackRequestUseCase

    @Inject lateinit var publishTtsPlaybackStatusUseCase: PublishTtsPlaybackStatusUseCase

    @Inject lateinit var removeTtsPlaybackRequestUseCase: RemoveTtsPlaybackRequestUseCase

    @Inject lateinit var ttsDataSourceFactory: TtsDataSource.Factory

    @Inject lateinit var logger: LoggingPort

    private var mediaSession: MediaSession? = null
    private var player: ExoPlayer? = null
    private var currentRequestId: String? = null

    override fun onCreate() {
        super.onCreate()
        initializePlayer()
        logger.debug(TAG, "TtsPlaybackService created and player initialized")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        if (isTrustedController(packageName, controllerInfo)) mediaSession else null

    // No onStartCommand override: the superclass contract handles media-button
    // events, and TtsMediaSessionCallback.onMediaButtonEvent swallows every
    // event except genuine media-notification taps (see the callback for
    // why). Legacy external play/pause/resume actions land here and are
    // ignored, because playback control only arrives through the trusted
    // MediaSession connection.

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopPlayback()
        super.onTaskRemoved(rootIntent)
    }

    /**
     * Starts playback for the given [requestId].
     * Creates ExoPlayer, builds a MediaItem from the request, and starts playback.
     */
    private fun startPlayback(requestId: String) {
        val request =
            resolveTtsPlaybackRequestUseCase(requestId) ?: run {
                logger.error(TAG, "Request not found in registry: $requestId")
                stopSelf()
                return
            }

        currentRequestId = requestId
        publishTtsPlaybackStatusUseCase(requestId, TtsPlaybackStatus.Initializing)

        val mediaItem =
            MediaItem
                .Builder()
                .setUri(Uri.parse(request.toUriString()))
                .setMimeType(request.audioMimeType)
                .setMediaMetadata(
                    MediaMetadata
                        .Builder()
                        .setTitle(request.notificationTitle)
                        .setArtist(request.notificationArtist)
                        .build(),
                ).build()

        player?.let { exoPlayer ->
            exoPlayer.setMediaItem(mediaItem)
            exoPlayer.prepare()
            exoPlayer.play()
        }

        logger.debug(TAG, "TTS playback started for request: $requestId")
    }

    private fun initializePlayer() {
        val mediaSourceFactory = DefaultMediaSourceFactory(ttsDataSourceFactory)

        val exoPlayer =
            ExoPlayer
                .Builder(this)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    true,
                ).setHandleAudioBecomingNoisy(true)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()

        exoPlayer.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    logger.debug(TAG, "TTS playback state changed: $playbackState")
                    when (playbackState) {
                        Player.STATE_ENDED -> {
                            logger.debug(TAG, "TTS playback completed")
                            finishPlayback(TtsPlaybackStatus.Completed)
                        }
                        Player.STATE_IDLE -> {
                            // If we're idle and not preparing, there was likely an error
                        }
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    logger.debug(TAG, "TTS isPlaying changed: $isPlaying")
                    if (isPlaying) {
                        currentRequestId?.let { publishTtsPlaybackStatusUseCase(it, TtsPlaybackStatus.Playing) }
                    } else {
                        val state = player?.playbackState
                        if (state == Player.STATE_READY) {
                            currentRequestId?.let { publishTtsPlaybackStatusUseCase(it, TtsPlaybackStatus.Paused) }
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    logger.error(TAG, "TTS playback error: ${error.message}", error)
                    finishPlayback(TtsPlaybackStatus.Error(error.message ?: "Playback failed", error))
                }
            },
        )

        player = exoPlayer
        val session =
            MediaSession
                .Builder(this, exoPlayer)
                // Random per-instance id: the default media notification
                // provider embeds it in its ACTION_MEDIA_BUTTON intent data
                // (androidx://media3.session/<id>), and the callback uses it
                // to tell genuine notification taps from foreign intents.
                // Media3's default id is the empty string, which any app
                // could forge, so it must never be relied on here.
                .setId(UUID.randomUUID().toString())
                .setCallback(TtsMediaSessionCallback())
                .build()
        mediaSession = session
        addSession(session)
    }

    private fun finishPlayback(status: TtsPlaybackStatus) {
        currentRequestId?.let { requestId ->
            publishTtsPlaybackStatusUseCase(requestId, status)
            removeTtsPlaybackRequestUseCase(requestId)
        }
        currentRequestId = null
        stopSelf()
    }

    fun stopPlayback() {
        currentRequestId?.let { requestId ->
            publishTtsPlaybackStatusUseCase(requestId, TtsPlaybackStatus.Stopped)
            removeTtsPlaybackRequestUseCase(requestId)
        }
        currentRequestId = null
        player?.stop()
    }

    override fun onDestroy() {
        currentRequestId?.let { requestId ->
            publishTtsPlaybackStatusUseCase(requestId, TtsPlaybackStatus.Stopped)
            removeTtsPlaybackRequestUseCase(requestId)
        }
        currentRequestId = null

        mediaSession?.let {
            removeSession(it)
            it.release()
        }
        mediaSession = null

        player?.release()
        player = null

        super.onDestroy()
        logger.debug(TAG, "TtsPlaybackService destroyed")
    }

    /**
     * Session callback.
     *
     * Media-button events are swallowed unless they come from this app's own
     * media notification. Returning true (handled) stops MediaSessionImpl
     * from applying the play/pause keycode to the player.
     *
     * Why the controller cannot be the discriminator: MediaSessionService
     * passes the connected media-notification controller to this callback for
     * every media-button intent while that controller is connected, and its
     * synthesized fallback controller otherwise. A foreign app's explicit
     * ACTION_MEDIA_BUTTON start at this service therefore arrives with the
     * same notification ControllerInfo as a genuine notification tap, and the
     * fallback's package name is copied from the intent component, so it can
     * even name this package. Neither package, uid, nor the trusted flag
     * separates the two cases.
     *
     * The intent data does. The default notification provider builds its
     * transport buttons as ACTION_MEDIA_BUTTON PendingIntents whose data is
     * `androidx://media3.session/<sessionId>` (PlaybackPendingIntentBuilder),
     * and that data is visible here unchanged. This service sets a random
     * UUID session id per instance (see [initializePlayer]), so only a
     * genuine notification tap can present it; a foreign app cannot guess
     * it, and media3 does not expose it to other apps.
     *
     * Tradeoff, stated plainly: headset and Bluetooth media buttons carry no
     * such data, so they stay swallowed and stop controlling TTS playback.
     * Notification transport buttons, in-app controls, and binder
     * MediaController connections from this app or trusted system
     * controllers (Android Auto) still work.
     */
    internal inner class TtsMediaSessionCallback : MediaSession.Callback {
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            mediaButtonIntent: Intent,
        ): Boolean = !isNotificationMediaButtonIntent(session.id, mediaButtonIntent)

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult =
            if (isTrustedController(packageName, controller)) {
                MediaSession.ConnectionResult.accept(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                        .buildUpon()
                        .add(COMMAND_PLAY_REQUEST)
                        .build(),
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                        .buildUpon()
                        .add(Player.COMMAND_STOP)
                        .build(),
                )
            } else {
                MediaSession.ConnectionResult.reject()
            }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (!isTrustedController(packageName, controller) || customCommand.customAction != COMMAND_PLAY_REQUEST.customAction) {
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED, Bundle.EMPTY))
            }
            val requestId = args.getString(EXTRA_REQUEST_ID)
            if (requestId == null) {
                logger.error(TAG, "Missing request ID in play session command")
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE, Bundle.EMPTY))
            }
            logger.debug(TAG, "Received play request for: $requestId")
            startPlayback(requestId)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, Bundle.EMPTY))
        }
    }

    companion object {
        private const val TAG = "TtsPlaybackService"

        /** Single trust predicate shared by [onGetSession] and the session callback. */
        internal fun isTrustedController(
            ownPackageName: String,
            controllerInfo: MediaSession.ControllerInfo,
        ): Boolean = controllerInfo.packageName == ownPackageName || controllerInfo.isTrusted

        /**
         * True only for the default media notification provider's buttons:
         * media3 embeds the session id as the data of its ACTION_MEDIA_BUTTON
         * PendingIntents (`androidx://media3.session/<id>`, see
         * PlaybackPendingIntentBuilder.createMediaButtonIntentInternal and
         * MediaSessionImpl.getSessionId). The id is a random UUID minted per
         * service instance in [initializePlayer], so no other sender can
         * present it. An empty id (media3's default) never matches.
         */
        internal fun isNotificationMediaButtonIntent(
            sessionId: String,
            intent: Intent,
        ): Boolean {
            if (sessionId.isEmpty()) return false
            val data = intent.data ?: return false
            if (data.scheme != SESSION_URI_SCHEME || data.authority != SESSION_URI_AUTHORITY) return false
            return data.pathSegments.firstOrNull() == sessionId
        }

        private const val SESSION_URI_SCHEME = "androidx"
        private const val SESSION_URI_AUTHORITY = "media3.session"

        internal val COMMAND_PLAY_REQUEST = SessionCommand("com.browntowndev.enclave.tts.PLAY_REQUEST", Bundle.EMPTY)
        internal const val EXTRA_REQUEST_ID = "request_id"

        // Legacy external intent actions, retained only so tests and logs can
        // name the strings external callers used. The service ignores them.
        internal const val LEGACY_ACTION_PLAY_REQUEST = "com.browntowndev.enclave.tts.PLAY"
        internal const val LEGACY_ACTION_PAUSE = "com.browntowndev.enclave.tts.PAUSE"
        internal const val LEGACY_ACTION_RESUME = "com.browntowndev.enclave.tts.RESUME"
    }
}
