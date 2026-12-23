package com.browntowndev.enclave.app.tts

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.browntowndev.enclave.application.port.media.TtsMediaStreamFactoryPort
import com.browntowndev.enclave.application.port.media.TtsMediaStreamServicePort
import com.browntowndev.enclave.application.port.media.TtsPlaybackRequest
import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import com.browntowndev.enclave.application.usecase.media.OpenTtsMediaStreamUseCase
import com.browntowndev.enclave.application.usecase.media.PublishTtsPlaybackStatusUseCase
import com.browntowndev.enclave.application.usecase.media.RemoveTtsPlaybackRequestUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveTtsPlaybackRequestUseCase
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.UUID

/**
 * Legacy external intent actions must never drive playback. The exported
 * MediaSessionService only accepts control through its trusted session
 * callback, so [TtsPlaybackService.onStartCommand] (inherited) ignores them.
 *
 * Seam limits: the legacy-action tests exercise the inherited onStartCommand
 * with the player uncreated (no onCreate), so they prove no playback side
 * effect and no stopSelf crash path for legacy actions. The media-button
 * tests build the real player/session via the private initializer (the
 * Hilt-generated onCreate refuses this plain test Application) and drive the
 * real MediaSessionService ACTION_MEDIA_BUTTON path plus the callback
 * directly, asserting foreign intents never reach the player while the
 * notification provider's own intent (session id in its data) is released
 * unhandled; they still cannot prove real ExoPlayer audio output or
 * on-hardware foreign dispatch, which need a device.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
class TtsPlaybackServiceTest {
    private lateinit var registry: InMemoryTtsPlaybackRegistry
    private lateinit var service: TtsPlaybackService

    @BeforeEach
    fun setUp() {
        registry = InMemoryTtsPlaybackRegistry()
        // buildService attaches a context without calling onCreate, so the
        // ExoPlayer stays uncreated and only the inherited onStartCommand runs.
        service = Robolectric.buildService(TtsPlaybackService::class.java).get()
        service.resolveTtsPlaybackRequestUseCase = ResolveTtsPlaybackRequestUseCase(registry)
        service.publishTtsPlaybackStatusUseCase = PublishTtsPlaybackStatusUseCase(registry)
        service.removeTtsPlaybackRequestUseCase = RemoveTtsPlaybackRequestUseCase(registry)
        service.logger = FakeLoggingPort()
        service.ttsDataSourceFactory =
            TtsDataSource.Factory(
                ResolveTtsPlaybackRequestUseCase(registry),
                OpenTtsMediaStreamUseCase(
                    object : TtsMediaStreamFactoryPort {
                        override fun create(
                            provider: ApiProvider,
                            credential: com.browntowndev.enclave.domain.model.config.TtsCredential,
                            baseUrl: String?,
                        ): TtsMediaStreamServicePort? = null
                    },
                    FakeApiKeyProvider(),
                ),
                FakeLoggingPort(),
            )
    }

    private fun registerRequest(requestId: String) {
        registry.register(
            TtsPlaybackRequest(
                requestId = requestId,
                text = "hello",
                provider = ApiProvider.OPENAI,
                voiceName = "alloy",
                modelName = "tts-1",
                baseUrl = null,
                credentialAlias = "openai-key",
            ),
        )
    }

    @Test
    fun legacyPlayRequest_doesNotStartPlaybackOrStopService() =
        runTest {
            registerRequest("req-1")
            registry.publishStatus("req-1", TtsPlaybackStatus.Paused)

            val intent =
                Intent().apply {
                    action = TtsPlaybackService.LEGACY_ACTION_PLAY_REQUEST
                    putExtra(TtsPlaybackService.EXTRA_REQUEST_ID, "req-1")
                }
            service.onStartCommand(intent, 0, 1)

            assertFalse(shadowOf(service).isStoppedBySelf)
            assertEquals(TtsPlaybackStatus.Paused, registry.observeStatus("req-1")?.first())
        }

    @Test
    fun legacyPlayRequestWithoutRequestId_doesNotStopService() {
        val intent = Intent().apply { action = TtsPlaybackService.LEGACY_ACTION_PLAY_REQUEST }

        service.onStartCommand(intent, 0, 1)

        assertFalse(shadowOf(service).isStoppedBySelf)
    }

    // ControllerInfo seam: Media3's createTestOnlyControllerInfo factory
    // (verified against media3-session 1.10.1 bytecode) constructs real
    // ControllerInfo instances under Robolectric.
    private fun controllerInfo(
        packageName: String,
        isTrusted: Boolean,
    ): MediaSession.ControllerInfo =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            packageName,
            1000,
            1,
            1,
            0,
            isTrusted,
            Bundle.EMPTY,
            false,
        )

    @Test
    fun isTrustedController_ownPackage_isTrusted() {
        val info = controllerInfo(service.packageName, isTrusted = false)

        assertTrue(TtsPlaybackService.isTrustedController(service.packageName, info))
    }

    @Test
    fun isTrustedController_untrustedForeignPackage_isNotTrusted() {
        val info = controllerInfo("com.example.other", isTrusted = false)

        assertFalse(TtsPlaybackService.isTrustedController(service.packageName, info))
    }

    @Test
    fun isTrustedController_trustedForeignPackage_isTrusted() {
        val info = controllerInfo("com.example.other", isTrusted = true)

        assertTrue(TtsPlaybackService.isTrustedController(service.packageName, info))
    }

    private fun mediaButtonIntent(keycode: Int): Intent =
        Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keycode))
        }

    /**
     * Builds the real ExoPlayer + MediaSession (with the production callback)
     * without service.onCreate: the Hilt-generated onCreate refuses the plain
     * Application this test class is configured with. Fields the initializer
     * needs are already set in setUp.
     */
    private fun initializePlayerWithoutHiltOnCreate() {
        val initializePlayer = TtsPlaybackService::class.java.getDeclaredMethod("initializePlayer")
        initializePlayer.isAccessible = true
        initializePlayer.invoke(service)
    }

    @Test
    fun onMediaButtonEvent_playPauseKeycodes_swallowedAndPlayerUntouched() {
        initializePlayerWithoutHiltOnCreate()
        try {
            val session = service.sessions.single()
            val player = session.player as ExoPlayer
            assertFalse(player.playWhenReady)
            val callback = service.TtsMediaSessionCallback()
            val foreignController = controllerInfo("com.example.other", isTrusted = false)

            listOf(
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE,
            ).forEach { keycode ->
                val handled = callback.onMediaButtonEvent(session, foreignController, mediaButtonIntent(keycode))

                assertTrue(handled, "media-button keycode $keycode must be swallowed as handled")
                assertFalse(player.playWhenReady)
                assertFalse(player.isPlaying)
                assertEquals(Player.STATE_IDLE, player.playbackState)
            }
        } finally {
            service.onDestroy()
        }
    }

    /**
     * End-to-end dispatch through MediaSessionService.onStartCommand.
     * Limit: with an idle player and the paused Robolectric looper this leg
     * proves the dispatch path swallows the event without touching the
     * player, but media3's deferred play/pause key handler would not run
     * here even unhandled; the mutation-sensitive proof that the keycode
     * never reaches the player is the direct callback test above plus the
     * impl bytecode (callback true returns handled before any key apply).
     */
    @Test
    fun mediaButtonStartCommand_playPauseKeycode_swallowedAndPlayerUntouched() {
        initializePlayerWithoutHiltOnCreate()
        try {
            val player = service.sessions.single().player as ExoPlayer
            assertFalse(player.playWhenReady)

            service.onStartCommand(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), 0, 42)

            assertFalse(player.playWhenReady)
            assertFalse(player.isPlaying)
            assertEquals(Player.STATE_IDLE, player.playbackState)
        } finally {
            service.onDestroy()
        }
    }

    // The connected media-notification controller (own package, non-zero
    // controller version, MediaNotificationManager connection hint), as
    // media3 constructs it for its internal MediaController.
    private fun notificationControllerInfo(): MediaSession.ControllerInfo {
        val hints =
            Bundle().apply {
                putBoolean("androidx.media3.session.MediaNotificationManager", true)
            }
        return MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            service.packageName,
            1000,
            1,
            1,
            0,
            true,
            hints,
            false,
        )
    }

    // A genuine notification transport tap: the default provider's
    // ACTION_MEDIA_BUTTON PendingIntent carries the session id as data.
    private fun notificationMediaButtonIntent(sessionId: String): Intent =
        mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE).apply {
            data = Uri.parse("androidx://media3.session/$sessionId")
            component = ComponentName(service.packageName, TtsPlaybackService::class.java.name)
        }

    @Test
    fun onMediaButtonEvent_notificationIntent_notSwallowed() {
        initializePlayerWithoutHiltOnCreate()
        try {
            val session = service.sessions.single()
            // The discriminator rests on this id being unguessable: it must
            // be a random UUID, not media3's empty-string default.
            assertEquals(session.id, UUID.fromString(session.id).toString())
            assertTrue(
                TtsPlaybackService.isNotificationMediaButtonIntent(session.id, notificationMediaButtonIntent(session.id)),
            )

            val callback = service.TtsMediaSessionCallback()
            val handled =
                callback.onMediaButtonEvent(session, notificationControllerInfo(), notificationMediaButtonIntent(session.id))

            // Not handled here: MediaSessionImpl then applies the keycode to
            // the player as the notification controller. That application is
            // deferred behind the paused Robolectric looper (see the
            // end-to-end test below), so handled=false at this seam is the
            // closest observable proof the toggle semantics are released.
            assertFalse(handled)
        } finally {
            service.onDestroy()
        }
    }

    @Test
    fun onMediaButtonEvent_foreignIntentWithGuessedSessionId_swallowedEvenWithNotificationController() {
        initializePlayerWithoutHiltOnCreate()
        try {
            val session = service.sessions.single()
            val player = session.player as ExoPlayer
            val callback = service.TtsMediaSessionCallback()
            // Even presenting the genuine notification ControllerInfo (which
            // media3 passes for every intent while it is connected) must not
            // help a foreign intent whose data names a guessed session id.
            val foreignIntents =
                listOf(
                    notificationMediaButtonIntent("00000000-0000-0000-0000-000000000000"),
                    notificationMediaButtonIntent(""),
                    mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
                )

            foreignIntents.forEach { intent ->
                val handled = callback.onMediaButtonEvent(session, notificationControllerInfo(), intent)

                assertTrue(handled, "foreign media-button intent must be swallowed as handled")
                assertFalse(player.playWhenReady)
                assertFalse(player.isPlaying)
                assertEquals(Player.STATE_IDLE, player.playbackState)
            }
        } finally {
            service.onDestroy()
        }
    }

    @Test
    fun legacyPauseAndResume_doNotChangePlaybackStatusOrStopService() =
        runTest {
            registerRequest("req-2")
            registry.publishStatus("req-2", TtsPlaybackStatus.Paused)

            service.onStartCommand(Intent().apply { action = TtsPlaybackService.LEGACY_ACTION_PAUSE }, 0, 1)
            service.onStartCommand(Intent().apply { action = TtsPlaybackService.LEGACY_ACTION_RESUME }, 0, 2)

            assertFalse(shadowOf(service).isStoppedBySelf)
            assertEquals(TtsPlaybackStatus.Paused, registry.observeStatus("req-2")?.first())
        }
}
