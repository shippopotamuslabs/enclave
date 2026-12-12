package com.browntowndev.enclave.app.tts

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLiveVoiceProviderRepository
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.media.TtsPlaybackRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.security.GetApiKeyUseCase
import com.browntowndev.enclave.application.usecase.settings.GetLiveVoiceProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * The controller starts the service with a plain explicit intent (no action)
 * and drives play/pause/resume over the MediaSession connection. Under
 * Robolectric the MediaController binder connection never completes, so
 * these tests prove intent shape and that pause/resume start no service;
 * they cannot prove audible playback without a device.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = Application::class)
class TtsPlaybackControllerTest {
    private lateinit var context: Context
    private lateinit var controller: TtsPlaybackController

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val ttsAsset =
            TtsProviderAsset(
                id = TtsProviderId("tts-1"),
                displayName = "OpenAI",
                provider = ApiProvider.OPENAI,
                voiceName = "alloy",
                modelName = "tts-1",
                baseUrl = null,
                credentialAlias = "openai-key",
            )
        val defaultModelRepository = FakeDefaultModelPort()
        defaultModelRepository.seed(
            DefaultModelAssignment(
                modelType = ModelType.TTS,
                localConfigId = null,
                apiConfigId = null,
                ttsProviderId = ttsAsset.id,
            ),
        )
        val resolveUseCase =
            ResolveAssignedModelSelectionUseCase(
                GetDefaultModelsUseCaseImpl(defaultModelRepository),
                GetLocalModelAssetsUseCaseImpl(
                    com.browntowndev.enclave.core.testing.FakeLocalModelPort(),
                ),
                GetApiModelAssetsUseCaseImpl(
                    com.browntowndev.enclave.core.testing.FakeApiModelPort(),
                ),
                GetTtsProvidersUseCase(FakeTtsProviderPort(listOf(ttsAsset))),
                GetLiveVoiceProvidersUseCase(FakeLiveVoiceProviderRepository()),
            )
        val apiKeyProvider = FakeApiKeyProvider()
        apiKeyProvider.saveApiKey("openai-key", "test-key")
        controller =
            TtsPlaybackController(
                context = context,
                resolveAssignedModelSelectionUseCase = resolveUseCase,
                getApiKeyUseCase = GetApiKeyUseCase(apiKeyProvider),
                ttsPlaybackRegistryUseCase =
                    TtsPlaybackRegistryUseCase(InMemoryTtsPlaybackRegistry()),
                logger = FakeLoggingPort(),
            )
    }

    private fun drainStartedServices() {
        val shadow = shadowOf(context as Application)
        while (shadow.nextStartedService != null) {
            // Drain intents queued by play() setup.
        }
    }

    private fun idleMainLooper() {
        // Robolectric delivers a fake onServiceConnected to Media3's
        // controller connection, which throws inside Media3 before the
        // future completes. The started-service record is already queued by
        // then, so swallow that harness failure and drain what remains.
        runCatching { shadowOf(Looper.getMainLooper()).idle() }
        runCatching { shadowOf(Looper.getMainLooper()).idle() }
    }

    @Test
    fun play_startsServiceWithPlainExplicitIntentAndNoLegacyAction() {
        controller.play("Hello")
        idleMainLooper()

        val started = shadowOf(context as Application).nextStartedService
        assertTrue(started != null)
        assertEquals(null, started?.action)
        assertEquals(
            TtsPlaybackService::class.java.name,
            started?.component?.className,
        )
    }

    @Test
    fun connectionFailure_stopsPromisedForegroundService() {
        controller.onMediaControllerConnectionFailed(RuntimeException("binder died"))

        val stopped = shadowOf(context as Application).nextStoppedService
        assertEquals(TtsPlaybackService::class.java.name, stopped?.component?.className)
    }

    @Test
    fun connectionCancellation_doesNotStopService() {
        controller.onMediaControllerConnectionFailed(kotlinx.coroutines.CancellationException("cancelled"))

        assertNull(shadowOf(context as Application).nextStoppedService)
    }

    @Test
    fun pauseAndResume_startNoServiceIntent() {
        controller.play("Hello")
        idleMainLooper()
        drainStartedServices()

        controller.pause()
        assertNull(shadowOf(context as Application).nextStartedService)

        controller.resume()
        assertNull(shadowOf(context as Application).nextStartedService)
    }
}
