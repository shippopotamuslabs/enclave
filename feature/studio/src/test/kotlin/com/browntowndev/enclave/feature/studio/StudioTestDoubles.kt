package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeAudioCapture
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMusicGenerationPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.core.testing.FakeWhisperInference
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.CreateAssistantPlaceholderUseCase
import com.browntowndev.enclave.application.usecase.chat.GenerateChatResponseUseCase
import com.browntowndev.enclave.application.usecase.chat.GenerateChatTitleUseCase
import com.browntowndev.enclave.application.usecase.chat.GetChatCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.chat.GetChatUseCase
import com.browntowndev.enclave.application.usecase.chat.ListenToSpeechUseCase
import com.browntowndev.enclave.application.usecase.chat.MergeDbMessagesWithOptimisticUseCase
import com.browntowndev.enclave.application.usecase.chat.MergeMessagesUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessFileAttachmentUseCase
import com.browntowndev.enclave.application.usecase.chat.SubmitPromptUseCase
import com.browntowndev.enclave.application.usecase.media.GenerateMusicUseCase
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveMediaProviderCapabilitiesUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure

/**
 * Recording use-case fakes for the studio suites (ENC-28). Each subclasses the
 * real use case (opened for testability) with dummy collaborators and overrides
 * invoke with test-controlled behavior.
 */

class FakeResolveMediaProviderCapabilitiesUseCase(
    var result: ProviderCapabilities,
) : ResolveMediaProviderCapabilitiesUseCase(
        GetProviderCapabilitiesUseCase(),
        FakeApiModelCatalogPort(),
    ) {
    val calls = mutableListOf<Pair<MediaProviderAsset?, MediaCapability>>()

    /** When set, invoke suspends until the gate completes (loading-state tests). */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun resolve(
        mediaProvider: MediaProviderAsset?,
        mediaCapability: MediaCapability,
    ): com.browntowndev.enclave.application.usecase.media.CapabilitiesResolution {
        calls += mediaProvider to mediaCapability
        gate?.await()
        return com.browntowndev.enclave.application.usecase.media.CapabilitiesResolution(capabilities = result)
    }

    override suspend fun invoke(
        mediaProvider: MediaProviderAsset?,
        mediaCapability: MediaCapability,
    ): ProviderCapabilities = resolve(mediaProvider, mediaCapability).capabilities
}

class FakeListenToSpeechUseCase : ListenToSpeechUseCase(
    FakeAudioCapture(),
    FakeWhisperInference(),
    FakeUtilityModelFile(),
    TestClock(),
    FakeSettingsPort(),
    StreamingSttPort { kotlinx.coroutines.flow.flowOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT)) },
) {
    val events = MutableSharedFlow<SpeechState>(extraBufferCapacity = 8)
    var callCount = 0

    override operator fun invoke(
        initialText: String,
        stopSignal: StateFlow<Boolean>,
        isPromptMode: Boolean,
    ): Flow<SpeechState> {
        callCount++
        return events
    }
}

/** ChatUseCases fake: only listenToSpeechUseCase is wired; the rest throw if touched. */
class FakeChatUseCases(
    override val listenToSpeechUseCase: ListenToSpeechUseCase,
) : ChatUseCases {
    private fun unused(): Nothing =
        throw UnsupportedOperationException("Not used by studio tests")

    override val createChatUseCase: com.browntowndev.enclave.application.usecase.chat.CreateChatUseCase
        get() = unused()
    override val createAssistantPlaceholderUseCase: CreateAssistantPlaceholderUseCase
        get() = unused()
    override val submitPromptUseCase: SubmitPromptUseCase
        get() = unused()
    override val mergeDbMessagesWithOptimisticUseCase: MergeDbMessagesWithOptimisticUseCase
        get() = unused()
    override val generateChatResponseUseCase: GenerateChatResponseUseCase
        get() = unused()
    override val getChatCapablePresetsUseCase: GetChatCapablePresetsUseCase
        get() = unused()
    override val generateChatTitleUseCase: GenerateChatTitleUseCase
        get() = unused()
    override val getChatUseCase: GetChatUseCase
        get() = unused()
    override val mergeMessagesUseCase: MergeMessagesUseCase
        get() = unused()
    override val processFileAttachmentUseCase: ProcessFileAttachmentUseCase
        get() = unused()
}

class FakeGenerateMusicUseCase :
    GenerateMusicUseCase(FakeDefaultModelPort(), FakeMediaProviderPort(), FakeMusicGenerationPort()) {
    var result: Result<ByteArray> = Result.success(ByteArray(0))
    val calls = mutableListOf<Pair<String, GenerationSettings>>()

    override suspend fun invoke(
        prompt: String,
        settings: GenerationSettings,
        override: StudioModelOverride?,
    ): Result<ByteArray> {
        calls += prompt to settings
        return result
    }
}
