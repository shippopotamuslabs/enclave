package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.LiveVoicePort
import com.browntowndev.enclave.application.port.media.LiveVoiceSession
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.settings.GetLiveVoiceProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLiveVoiceProviderRepository
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Recording [LiveVoiceSession] fake: every operation is captured for assertions. */
private class RecordingLiveVoiceSession : LiveVoiceSession {
    val eventsFlow = MutableSharedFlow<LiveVoiceEvent>(extraBufferCapacity = 8)
    val sentAudio = mutableListOf<ByteArray>()
    val toolResults = mutableListOf<Triple<String, String, String>>()
    var cancelAssistantResponseCallCount = 0
    var closeCallCount = 0
    var closeFailure: Throwable? = null

    override fun events(): Flow<LiveVoiceEvent> = eventsFlow

    override suspend fun sendAudio(pcm16: ByteArray) {
        sentAudio += pcm16
    }

    override suspend fun commitTurn() = Unit

    override suspend fun cancelAssistantResponse() {
        cancelAssistantResponseCallCount++
    }

    override suspend fun close() {
        closeCallCount++
        closeFailure?.let { throw it }
    }

    override suspend fun sendToolResult(
        callId: String,
        name: String,
        resultJson: String,
    ) {
        toolResults += Triple(callId, name, resultJson)
    }
}

/** Recording [LiveVoicePort] fake: returns the canned [openSessionResult]. */
private class FakeLiveVoicePort : LiveVoicePort {
    var openSessionResult: Result<LiveVoiceSession> =
        Result.failure(IllegalStateException("FakeLiveVoicePort.openSessionResult not set"))

    override suspend fun openSession(
        asset: LiveVoiceProviderAsset,
        apiKey: String,
        tools: List<ToolDefinition>,
    ): Result<LiveVoiceSession> = openSessionResult
}

/**
 * ENC-786: [LiveVoiceSessionController] open/attach split. `open()` must not
 * attach, so a stale open can never be routed to; `attach()` routes and
 * closes whatever it replaces; `closeIn` detaches and closes exactly once.
 */
class LiveVoiceSessionControllerTest {
    private val defaultModelRepository = FakeDefaultModelPort()
    private val liveVoiceProviderRepository = FakeLiveVoiceProviderRepository()
    private val liveVoicePort = FakeLiveVoicePort()
    private val apiKeyProvider = FakeApiKeyProvider()

    private val liveVoiceAsset =
        LiveVoiceProviderAsset(
            id = LiveVoiceProviderId("lv-1"),
            displayName = "OpenAI RT",
            provider = ApiProvider.OPENAI,
            voiceName = "alloy",
            modelName = null,
            baseUrl = null,
            credentialAlias = "alias",
        )

    private val controller =
        LiveVoiceSessionController(
            LiveVoiceSessionUseCase(
                ResolveAssignedModelSelectionUseCase(
                    GetDefaultModelsUseCaseImpl(defaultModelRepository),
                    GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
                    GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
                    GetTtsProvidersUseCase(FakeTtsProviderPort()),
                    GetLiveVoiceProvidersUseCase(liveVoiceProviderRepository),
                ),
                liveVoicePort,
                apiKeyProvider,
            ),
        )

    init {
        defaultModelRepository.seed(
            DefaultModelAssignment(
                modelType = ModelType.LIVE_VOICE,
                liveVoiceProviderId = liveVoiceAsset.id,
            ),
        )
        liveVoiceProviderRepository.emit(listOf(liveVoiceAsset))
        apiKeyProvider.saveApiKey("alias", "sk-live")
    }

    @Test
    fun `open returns the result without attaching its session`() =
        runTest {
            val session = RecordingLiveVoiceSession()
            liveVoicePort.openSessionResult = Result.success(session)

            val result = controller.open()

            assertTrue(result.isSuccess)
            assertEquals(session, result.getOrNull()?.session)
            assertEquals(liveVoiceAsset, result.getOrNull()?.asset)
            // Nothing is attached: operations are no-ops and events are empty.
            controller.sendAudio(byteArrayOf(1))
            controller.cancelAssistantResponse()
            assertTrue(session.sentAudio.isEmpty())
            assertEquals(0, session.cancelAssistantResponseCallCount)
            assertEquals(emptyList<LiveVoiceEvent>(), controller.events().toList())
        }

    @Test
    fun `open failure leaves the attached session untouched`() =
        runTest {
            val attached = RecordingLiveVoiceSession()
            controller.attach(attached)
            liveVoicePort.openSessionResult = Result.failure(IllegalStateException("boom"))

            val result = controller.open()

            assertTrue(result.isFailure)
            controller.sendAudio(byteArrayOf(7))
            assertEquals(1, attached.sentAudio.size)
            assertEquals(0, attached.closeCallCount)
        }

    @Test
    fun `attach routes events and operations to the session`() =
        runTest {
            val session = RecordingLiveVoiceSession()
            controller.attach(session)

            val received = async { controller.events().first() }
            runCurrent()
            session.eventsFlow.emit(LiveVoiceEvent.Connected)
            assertEquals(LiveVoiceEvent.Connected, received.await())

            controller.sendAudio(byteArrayOf(1, 2))
            controller.cancelAssistantResponse()
            controller.sendToolResult("call-1", "tool", "{}")
            assertEquals(1, session.sentAudio.size)
            assertEquals(1, session.cancelAssistantResponseCallCount)
            assertEquals(listOf(Triple("call-1", "tool", "{}")), session.toolResults)
        }

    @Test
    fun `attach closes the session it replaces and reroutes`() =
        runTest {
            val first = RecordingLiveVoiceSession()
            val second = RecordingLiveVoiceSession()
            controller.attach(first)

            controller.attach(second)

            assertEquals(1, first.closeCallCount)
            controller.sendAudio(byteArrayOf(3))
            assertTrue(first.sentAudio.isEmpty())
            assertEquals(1, second.sentAudio.size)
        }

    @Test
    fun `attach of the already active session is a no-op`() =
        runTest {
            val session = RecordingLiveVoiceSession()
            controller.attach(session)

            controller.attach(session)

            assertEquals(0, session.closeCallCount)
        }

    @Test
    fun `closeIn closes the attached session exactly once and detaches it`() =
        runTest {
            val session = RecordingLiveVoiceSession()
            controller.attach(session)
            val failures = mutableListOf<Throwable>()

            controller.closeIn(backgroundScope) { failures += it }
            advanceUntilIdle()

            assertEquals(1, session.closeCallCount)
            assertTrue(failures.isEmpty())
            // Detached: further operations and closeIn calls are no-ops.
            controller.sendAudio(byteArrayOf(9))
            controller.closeIn(backgroundScope) { failures += it }
            advanceUntilIdle()
            assertTrue(session.sentAudio.isEmpty())
            assertEquals(1, session.closeCallCount)
        }

    @Test
    fun `closeIn reports close failures to onFailure`() =
        runTest {
            val session = RecordingLiveVoiceSession()
            val failure = IllegalStateException("close failed")
            session.closeFailure = failure
            controller.attach(session)
            val failures = mutableListOf<Throwable>()

            controller.closeIn(backgroundScope) { failures += it }
            advanceUntilIdle()

            assertEquals(listOf(failure), failures)
        }

    @Test
    fun `closeIn with no session is a no-op`() =
        runTest {
            val failures = mutableListOf<Throwable>()

            controller.closeIn(backgroundScope) { failures += it }
            advanceUntilIdle()

            assertTrue(failures.isEmpty())
        }
}
