package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.domain.util.SystemClock

import com.browntowndev.enclave.application.usecase.chat.CreateChatUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeAudioCapture
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeLiveVoiceProviderRepository
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeChatInferenceExecutorPort
import com.browntowndev.enclave.core.testing.FakeOnDeviceInferenceCancellationPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeUiSelectionRepository
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.core.testing.FakeWhisperInference
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.domain.model.artifact.ArtifactExportOutcome
import com.browntowndev.enclave.domain.model.artifact.ExportArtifactDocumentsCommand
import com.browntowndev.enclave.application.port.cloud.CloudDocumentExtractorPort
import com.browntowndev.enclave.application.port.docgen.DocumentGeneratorPort
import com.browntowndev.enclave.application.port.inference.ChatTitleGeneratorPort
import com.browntowndev.enclave.application.port.inference.PipelineExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.port.media.FileAttachmentMetadata
import com.browntowndev.enclave.application.port.media.FileAttachmentPort
import com.browntowndev.enclave.application.port.media.ImageAttachmentStoragePort
import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.LiveVoicePort
import com.browntowndev.enclave.application.port.media.LiveVoiceSessionPort
import com.browntowndev.enclave.application.port.media.RealtimeAudioCapturePort
import com.browntowndev.enclave.application.port.media.RealtimeCaptureEvent
import com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort
import com.browntowndev.enclave.application.port.media.StreamingAudioConfig
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.media.VoiceChatAudioRoutePort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SharePort
import com.browntowndev.enclave.application.usecase.artifact.ExportArtifactDocumentsUseCase
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.settings.ObserveByokEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveLocalEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetByokModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.SetLocalModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetProvidedMediaModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.domain.model.chat.AssistantPlaceholderResult
import com.browntowndev.enclave.application.usecase.chat.ChatCapablePresets
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.CreateAssistantPlaceholderUseCase
import com.browntowndev.enclave.application.usecase.chat.CreateUserMessageUseCase
import com.browntowndev.enclave.application.usecase.chat.GenerateChatResponseUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.GenerateChatTitleUseCase
import com.browntowndev.enclave.application.usecase.chat.GetChatCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.chat.GetChatUseCase
import com.browntowndev.enclave.application.usecase.chat.GetModelDisplayNameUseCase
import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.application.usecase.chat.ListenToSpeechUseCase
import com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionOpenResult
import com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionUseCase
import com.browntowndev.enclave.application.usecase.chat.MergeDbMessagesWithOptimisticUseCase
import com.browntowndev.enclave.application.usecase.chat.MergeMessagesUseCase
import com.browntowndev.enclave.application.usecase.chat.PersistVoiceTurnUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessFileAttachmentUseCase
import com.browntowndev.enclave.application.usecase.chat.RollbackPromptSubmissionUseCase
import com.browntowndev.enclave.application.usecase.chat.StageImageAttachmentUseCase
import com.browntowndev.enclave.domain.model.chat.SubmitPromptRequest
import com.browntowndev.enclave.application.usecase.chat.SubmitPromptUseCase
import com.browntowndev.enclave.domain.model.chat.UserPromptResult
import com.browntowndev.enclave.application.usecase.inference.CancelInferenceUseCase
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.application.usecase.settings.GetLiveVoiceProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.GetSettingsUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.ResolvedAssignedModelSelection
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsDataControlsUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsDeletionUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLocalModelUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.application.usecase.share.ImportSharedChatUseCase
import com.browntowndev.enclave.application.usecase.share.ShareChatUseCase
import com.browntowndev.enclave.domain.model.share.ShareOption
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.application.port.media.SpeechState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure

// ---------- Ports ----------

/** Fake [InferenceLockManager] (ENC-28). */
class FakeInferenceLockManager : InferenceLockManager {
    override val isInferenceBlocked: MutableStateFlow<Boolean> = MutableStateFlow(false)
    var acquireResult: Boolean = true
    val acquiredTypes = mutableListOf<InferenceType>()
    val releasedTypes = mutableListOf<InferenceType>()
    var forceReleaseCount = 0

    override fun acquireLock(inferenceType: InferenceType): Boolean {
        acquiredTypes += inferenceType
        return acquireResult
    }

    override fun releaseLock(inferenceType: InferenceType) {
        releasedTypes += inferenceType
    }

    override fun forceReleaseOnDeviceLock() {
        forceReleaseCount++
    }
}

/** Fake [ToolExecutionEventPort] (ENC-28). */
class FakeToolExecutionEventPort : ToolExecutionEventPort {
    override val events: MutableSharedFlow<ToolExecutionEvent> = MutableSharedFlow(extraBufferCapacity = 16)
}

/** Fake [PipelineExecutorPort] (ENC-28). */
class FakePipelineExecutorPort : PipelineExecutorPort {
    var pipelineFlow: Flow<MessageGenerationState> = emptyFlow()
    val executeCalls = mutableListOf<String>()
    val stopCalls = mutableListOf<String>()
    var lastSeatOverrides: Map<ModelType, ChatModelOverride> = emptyMap()

    override fun executePipeline(
        chatId: String,
        userMessage: String,
        userMessageId: MessageId?,
        assistantMessageId: MessageId?,
        toolingEnabled: Boolean,
        seatOverrides: Map<ModelType, ChatModelOverride>,
    ): Flow<MessageGenerationState> {
        executeCalls += chatId
        lastSeatOverrides = seatOverrides
        return pipelineFlow
    }

    override suspend fun stopPipeline(pipelineId: String) {
        stopCalls += pipelineId
    }

}

/** Dummy [ChatTitleGeneratorPort] (ENC-28). */
object FakeChatTitleGeneratorPort : ChatTitleGeneratorPort {
    override suspend fun generateTitle(prompt: String): String? = null
}

/** Dummy [FileAttachmentPort] (ENC-28). */
object FakeFileAttachmentPort : FileAttachmentPort {
    override suspend fun readFileContent(uri: String): FileAttachmentMetadata =
        FileAttachmentMetadata(name = "file", mimeType = null, content = "")

    override suspend fun readBytes(uri: String): ByteArray = ByteArray(0)
}

/** Dummy [CloudDocumentExtractorPort] (ENC-28). */
object FakeCloudDocumentExtractorPort : CloudDocumentExtractorPort {
    override suspend fun extractText(uri: String, mimeType: String): FileAttachmentMetadata =
        FileAttachmentMetadata(name = "file", mimeType = mimeType, content = "")
}

/** Dummy [ImageAttachmentStoragePort] (ENC-28). */
object FakeImageAttachmentStoragePort : ImageAttachmentStoragePort {
    override suspend fun stageImage(sourceUri: String): String = sourceUri

    override suspend fun readImageBytes(sourceUri: String): com.browntowndev.enclave.domain.model.media.MediaFileReadResult =
        com.browntowndev.enclave.domain.model.media.MediaFileReadResult.NotFound
}

/** Fake [LiveVoiceSessionPort] (ENC-28). */
class FakeLiveVoiceSession : LiveVoiceSessionPort {
    val eventsFlow = MutableSharedFlow<LiveVoiceEvent>(extraBufferCapacity = 8)
    var closeCount = 0

    override fun events(): Flow<LiveVoiceEvent> = eventsFlow

    override suspend fun sendAudio(pcm16: ByteArray) = Unit

    override suspend fun commitTurn() = Unit

    override suspend fun cancelAssistantResponse() = Unit

    override suspend fun close() {
        closeCount++
    }

    override suspend fun sendToolResult(callId: String, name: String, resultJson: String) = Unit
}

/** Fake [LiveVoicePort] (ENC-28). */
class FakeLiveVoicePort : LiveVoicePort {
    val session = FakeLiveVoiceSession()
    var openResult: Result<LiveVoiceSessionPort> = Result.success(session)
    var openCount = 0

    override suspend fun openSession(
        asset: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset,
        apiKey: String,
        tools: List<com.browntowndev.enclave.domain.model.inference.ToolDefinition>,
    ): Result<LiveVoiceSessionPort> {
        openCount++
        return openResult
    }
}

/** Fake [RealtimeAudioCapturePort] (ENC-28). */
class FakeRealtimeAudioCapturePort : RealtimeAudioCapturePort {
    var eventsFlow: Flow<RealtimeCaptureEvent> = emptyFlow()

    override fun captureEvents(sampleRate: Int): Flow<RealtimeCaptureEvent> = eventsFlow
}

/** Fake [StreamingAudioPlayerPort] (ENC-28). */
class FakeStreamingAudioPlayerPort : StreamingAudioPlayerPort {
    var initialized: Boolean = false
    val enqueuedChunks = mutableListOf<ByteArray>()
    var startCount = 0
    var stopCount = 0

    override suspend fun initialize(config: StreamingAudioConfig) {
        initialized = true
    }

    override suspend fun enqueueChunk(audioChunk: ByteArray) {
        enqueuedChunks += audioChunk
    }

    override fun startPlayback() {
        startCount++
    }

    override fun stop() {
        stopCount++
    }

    override fun isInitialized(): Boolean = initialized
}

/** Fake [VoiceChatAudioRoutePort] (ENC-28). */
class FakeVoiceChatAudioRoutePort : VoiceChatAudioRoutePort {
    var activateCount = 0
    var deactivateCount = 0

    override fun activateSpeakerphone() {
        activateCount++
    }

    override fun deactivateSpeakerphone() {
        deactivateCount++
    }
}

/** Dummy [SharePort] (ENC-28). */
class FakeShareRepositoryPort : SharePort {
    var sharedChat: SharedChat =
        SharedChat(id = "share-1", messages = emptyList(), createdAt = 0L, expiresAt = 0L, shareUrl = "https://share.example/1", sourceChatId = null)

    override suspend fun shareChat(messages: List<Message>, chatId: ChatId?): SharedChat = sharedChat

    override suspend fun getSharedChat(shareId: String): SharedChat? = null
}

// ---------- Chat use-case fakes ----------

/** Recording [SubmitPromptUseCase] fake (ENC-28). */
class FakeSubmitPromptUseCase :
    SubmitPromptUseCase(
        CreateUserMessageUseCase(
            FakeTransactionProvider(),
            FakeMessagePort(),
            CreateChatUseCase(FakeChatPort(), SystemClock()),
            clock = SystemClock(),
        ),
        FakeCreateAssistantPlaceholderUseCase(),
        RollbackPromptSubmissionUseCase(FakeMessagePort(), FakeChatPort(), FakeTransactionProvider()),
        FakeCloudSyncPort(),
        FakeGenerateChatTitleUseCase(),
    ) {
    val calls = mutableListOf<SubmitPromptRequest>()

    /** When set, invoke returns this; when null, a default result built from the request ids is used. */
    var result: UserPromptResult? = null

    /** When set, invoke throws this after recording the call. */
    var failure: Throwable? = null

    /** When set, fully controls invoke (gates, dynamic results). Takes precedence over result/failure. */
    var behavior: (suspend (SubmitPromptRequest) -> UserPromptResult)? = null

    override suspend fun invoke(request: SubmitPromptRequest): UserPromptResult {
        calls += request
        behavior?.let { return it(request) }
        failure?.let { throw it }
        return result
            ?: UserPromptResult(
                userMessageId = MessageId("user-1"),
                chatId = ChatId("chat-1"),
                userMessageCreatedAtMillis = 100L,
            )
    }
}

/** Recording [CreateAssistantPlaceholderUseCase] fake (ENC-28). */
class FakeCreateAssistantPlaceholderUseCase :
    CreateAssistantPlaceholderUseCase(FakeMessagePort()) {
    val calls = mutableListOf<MessageId>()

    /** When set, invoke throws this after recording the call. */
    var failure: Throwable? = null

    /** When set, invoke signals entry here and suspends until [gate] completes (ENC-1265 Fix2). */
    var entered: CompletableDeferred<Unit>? = null
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun invoke(
        chatId: ChatId,
        userMessageCreatedAtMillis: Long,
        assistantMessageId: MessageId,
        scheduleCloudSync: Boolean,
    ): AssistantPlaceholderResult {
        calls += assistantMessageId
        failure?.let { throw it }
        entered?.complete(Unit)
        gate?.await()
        return AssistantPlaceholderResult(assistantMessageId = assistantMessageId)
    }
}

/** Shared fakes for [FakeGenerateChatResponseUseCase] so its supertype wiring uses one set. */
class FakeGenerateDeps {
    val chatPort = FakeChatPort()
    val messagePort = FakeMessagePort()
    val extractedUrlTracker = FakeExtractedUrlTracker()
    val embeddingEngine = FakeEmbeddingEngine()
    val snapshotPort = FakeActiveChatTurnSnapshotPort()
    val clock = SystemClock()
}

/** Recording [GenerateChatResponseUseCase] fake (ENC-28). */
class FakeGenerateChatResponseUseCase(deps: FakeGenerateDeps = FakeGenerateDeps()) :
    GenerateChatResponseUseCase(
        pipelineExecutor = FakePipelineExecutorPort(),
        chatRepository = deps.chatPort,
        messageRepository = deps.messagePort,
        activeModelProvider = FakeActiveModelProvider(),
        extractedUrlTracker = deps.extractedUrlTracker,
        chatInferenceExecutor = FakeChatInferenceExecutorPort(),
        embeddingEngine = deps.embeddingEngine,
        activeChatTurnSnapshotPort = deps.snapshotPort,
        inferenceLockManager = FakeInferenceLockManager(),
        clock = deps.clock, ioDispatcher = Dispatchers.IO, defaultDispatcher = Dispatchers.Default,
        turnSessionFactory =
            TurnSessionFactory(
                chatPort = deps.chatPort,
                snapshotPort = deps.snapshotPort,
                clock = deps.clock,
                embeddingEngine = deps.embeddingEngine,
                messagePort = deps.messagePort,
                extractedUrlTracker = deps.extractedUrlTracker,
            ),
        turnSessionRegistry = TurnSessionRegistry(),) {
    data class Args(
        val prompt: String,
        val userMessageId: MessageId,
        val assistantMessageId: MessageId,
        val chatId: ChatId,
        val responseMode: ChatResponseMode,
        val backgroundInferenceEnabled: Boolean,
    )

    val calls = mutableListOf<Args>()
    var flow: Flow<AccumulatedMessages> = emptyFlow()

    override fun invoke(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        responseMode: ChatResponseMode,
        backgroundInferenceEnabled: Boolean,
    ): Flow<AccumulatedMessages> {
        calls += Args(prompt, userMessageId, assistantMessageId, chatId, responseMode, backgroundInferenceEnabled)
        return flow
    }
}

/** Flow-backed [GetChatUseCase] fake (ENC-28). */
class FakeGetChatUseCase : GetChatUseCase(FakeChatPort()) {
    var flow: Flow<List<Message>> = MutableStateFlow(emptyList())

    /** Per-chat flows; consulted before [flow] so navigation tests can serve distinct chats. */
    val flowsByChatId = mutableMapOf<ChatId, Flow<List<Message>>>()
    val calls = mutableListOf<ChatId>()

    override fun invoke(chatId: ChatId): Flow<List<Message>> {
        calls += chatId
        return flowsByChatId[chatId] ?: flow
    }
}

/**
 * Flow-backed [GetChatCapablePresetsUseCase] fake (ENC-28). Set
 * [useRealImplementation] to run the real filtering logic over the injected
 * port fakes instead of returning [flow] (ENC-623 R1).
 */
class FakeGetChatCapablePresetsUseCase(
    authManager: FakeAuthManager = FakeAuthManager(),
    enabledModelsPort: FakeEnabledModelsPort = FakeEnabledModelsPort(),
    providedCatalogPort: FakeProvidedCatalogPort = FakeProvidedCatalogPort(),
    liveCatalogPort: FakeLiveProvidedCatalogPort =
        FakeLiveProvidedCatalogPort(initialCatalog = providedCatalogPort.snapshot.value.roster),
) :
    GetChatCapablePresetsUseCase(
        FakeLocalModelPort(),
        FakeApiModelPort(),
        authManager,
        enabledModelsPort,
        ObserveProvidedRosterUseCase(providedCatalogPort, liveCatalogPort),
        FakeByokEnabledModelsPort(),
        FakeLocalEnabledModelsPort(),
        ObserveAccountPresenceUseCase(authManager, FakeSettingsPort()),
    ) {
    var flow: Flow<ChatCapablePresets> =
        flowOf(ChatCapablePresets(localAssets = emptyList(), apiAssets = emptyList()))
    var callCount = 0
    var useRealImplementation = false

    override fun invoke(): Flow<ChatCapablePresets> {
        callCount++
        return if (useRealImplementation) super.invoke() else flow
    }
}

/** Recording [GenerateChatTitleUseCase] fake (ENC-28). */
class FakeGenerateChatTitleUseCase :
    GenerateChatTitleUseCase(FakeChatTitleGeneratorPort, FakeChatPort()) {
    val calls = mutableListOf<ChatId>()

    override suspend fun invoke(chatId: ChatId, prompt: String) {
        calls += chatId
    }
}

/** Recording [ProcessFileAttachmentUseCase] fake (ENC-28). */
class FakeProcessFileAttachmentUseCase :
    ProcessFileAttachmentUseCase(FakeFileAttachmentPort, FakeCloudDocumentExtractorPort) {
    val calls = mutableListOf<String>()
    var result: FileAttachmentMetadata = FileAttachmentMetadata(name = "file", mimeType = null, content = "")

    override suspend fun invoke(uri: String): FileAttachmentMetadata {
        calls += uri
        return result
    }
}

/** Recording [ListenToSpeechUseCase] fake (ENC-28), mirroring the studio fake. */
class FakeListenToSpeechUseCase :
    ListenToSpeechUseCase(
        FakeAudioCapture(),
        FakeWhisperInference(),
        FakeUtilityModelFile(),
        TestClock(),
        FakeSettingsPort(),
        StreamingSttPort { kotlinx.coroutines.flow.flowOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT)) },
    ) {
    val events = MutableSharedFlow<SpeechState>(extraBufferCapacity = 8)
    var callCount = 0
    val stopSignals = mutableListOf<StateFlow<Boolean>>()

    override fun invoke(
        initialText: String,
        stopSignal: StateFlow<Boolean>,
        isPromptMode: Boolean,
    ): Flow<SpeechState> {
        callCount++
        stopSignals += stopSignal
        return events
    }
}

/** Recording [StageImageAttachmentUseCase] fake (ENC-28). */
class FakeStageImageAttachmentUseCase : StageImageAttachmentUseCase(FakeImageAttachmentStoragePort) {
    val calls = mutableListOf<String>()
    var result: String? = null

    /** Per-source-URI staged results; consulted before [result]. */
    val resultsByUri = mutableMapOf<String, String>()

    override suspend fun invoke(sourceUri: String): String {
        calls += sourceUri
        return resultsByUri[sourceUri] ?: result ?: sourceUri
    }
}

/** Recording [GetModelDisplayNameUseCase] fake (ENC-28). */
class FakeGetModelDisplayNameUseCase : GetModelDisplayNameUseCase(FakeActiveModelProvider()) {
    var result: ModelDisplayNameResult = ModelDisplayNameResult.Resolved("Test Model")
    val calls = mutableListOf<ModelType>()

    override suspend fun invoke(modelType: ModelType): ModelDisplayNameResult {
        calls += modelType
        return result
    }
}

/** Recording [CancelInferenceUseCase] fake (ENC-28). */
class FakeCancelInferenceUseCase :
    CancelInferenceUseCase(
        FakeChatInferenceExecutorPort(),
        FakeOnDeviceInferenceCancellationPort(),
        FakeInferenceLockManager(),
    ) {
    var callCount = 0

    override fun invoke() {
        callCount++
    }
}

/** Recording [LiveVoiceSessionUseCase] fake (ENC-28). */
class FakeLiveVoiceSessionUseCase :
    LiveVoiceSessionUseCase(
        FakeResolveAssignedModelSelectionUseCase(),
        FakeLiveVoicePort(),
        FakeApiKeyProvider(),
    ) {
    var callCount = 0
    var result: Result<LiveVoiceSessionOpenResult> =
        Result.failure(IllegalStateException("FakeLiveVoiceSessionUseCase result not set"))

    override suspend fun invoke(): Result<LiveVoiceSessionOpenResult> {
        callCount++
        return result
    }
}

/** Recording [PersistVoiceTurnUseCase] fake (ENC-28). */
class FakePersistVoiceTurnUseCase :
    PersistVoiceTurnUseCase(
        CreateUserMessageUseCase(
            FakeTransactionProvider(),
            FakeMessagePort(),
            CreateChatUseCase(FakeChatPort(), SystemClock()),
            clock = SystemClock(),
        ),
        FakeMessagePort(),
        FakeChatPort(),
        FakeGenerateChatTitleUseCase(),
        clock = SystemClock(),
    ) {
    data class Args(
        val chatId: ChatId?,
        val userText: String,
        val assistantText: String,
        val webSearchSources: List<com.browntowndev.enclave.domain.model.chat.WebSearchSource>,
        val assistantMessageId: MessageId?,
    )

    var callCount = 0
    val calls = mutableListOf<Args>()

    /** When set, invoke returns this instead of the passed chatId. */
    var resultChatId: ChatId? = null

    override suspend fun invoke(
        chatId: ChatId?,
        userText: String,
        assistantText: String,
        webSearchSources: List<com.browntowndev.enclave.domain.model.chat.WebSearchSource>,
        assistantMessageId: MessageId?,
    ): ChatId {
        callCount++
        calls += Args(chatId, userText, assistantText, webSearchSources, assistantMessageId)
        return resultChatId ?: chatId ?: ChatId("voice-chat")
    }
}

/** Recording [ShareChatUseCase] fake (ENC-28). */
class FakeShareChatUseCase :
    ShareChatUseCase(FakeShareRepositoryPort(), FakeChatUseCases()) {
    val calls = mutableListOf<ShareOption>()
    var result: Result<SharedChat> =
        Result.success(SharedChat(id = "share-1", messages = emptyList(), createdAt = 0L, expiresAt = 0L, shareUrl = "https://share.example/1", sourceChatId = null))

    override suspend fun invoke(option: ShareOption): Result<SharedChat> {
        calls += option
        return result
    }

    val getSharedChatCalls = mutableListOf<String>()
    var getSharedChatResult: Result<SharedChat?> = Result.success(null)

    /** When set, fully controls getSharedChat (gates, per-share results). Takes precedence. */
    var getSharedChatBehavior: (suspend (String) -> Result<SharedChat?>)? = null

    override suspend fun getSharedChat(shareReference: String): Result<SharedChat?> {
        getSharedChatCalls += shareReference
        getSharedChatBehavior?.let { return it(shareReference) }
        return getSharedChatResult
    }
}

/** Dummy [DocumentGeneratorPort] (ENC-28). */
object FakeDocumentGeneratorPort : DocumentGeneratorPort {
    override suspend fun generateWordDocument(json: String): Result<ByteArray> = Result.success(ByteArray(0))

    override suspend fun generatePdfDocument(json: String): Result<ByteArray> = Result.success(ByteArray(0))
}

/** Dummy [SaveBinaryToDownloadsPort] (ENC-28). */
class FakeSaveBinaryToDownloadsPort : SaveBinaryToDownloadsPort {
    val savedFiles = mutableListOf<String>()

    override suspend fun save(
        bytes: ByteArray,
        displayName: String,
        mimeType: String,
    ): Result<Unit> {
        savedFiles += displayName
        return Result.success(Unit)
    }
}

/** Recording [ExportArtifactDocumentsUseCase] fake (ENC-28). */
class FakeExportArtifactDocumentsUseCase :
    ExportArtifactDocumentsUseCase(
        FakeDocumentGeneratorPort,
        FakeShareMediaPort(),
        FakeSaveBinaryToDownloadsPort(),
        ioDispatcher = Dispatchers.IO,
    ) {
    val calls = mutableListOf<ExportArtifactDocumentsCommand>()
    var result: Result<ArtifactExportOutcome> = Result.success(ArtifactExportOutcome.Shared(fileCount = 0))

    override suspend fun invoke(command: ExportArtifactDocumentsCommand): Result<ArtifactExportOutcome> {
        calls += command
        return result
    }
}

/** Recording [ImportSharedChatUseCase] fake (ENC-28). */
class FakeImportSharedChatUseCase : ImportSharedChatUseCase(FakeChatPort(), FakeMessagePort(), clock = SystemClock()) {
    val calls = mutableListOf<SharedChat>()
    var result: ChatId = ChatId("imported-chat")

    /** When set, [invoke] suspends on this latch first, making races deterministic. */
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** When set, [invoke] throws this after recording the call. */
    var failure: Throwable? = null

    override suspend fun invoke(sharedChat: SharedChat): ChatId {
        gate?.await()
        calls += sharedChat
        failure?.let { throw it }
        return result
    }
}

/** Real [com.browntowndev.enclave.application.usecase.artifact.ExportArtifactDocumentsUseCase] over dummy ports (ENC-28). */
fun fakeExportArtifactDocumentsUseCase(): com.browntowndev.enclave.application.usecase.artifact.ExportArtifactDocumentsUseCase =
    com.browntowndev.enclave.application.usecase.artifact.ExportArtifactDocumentsUseCase(
        documentGeneratorPort = FakeDocumentGeneratorPort,
        shareMediaPort = com.browntowndev.enclave.core.testing.FakeShareMediaPort(),
        saveBinaryToDownloadsPort =
            com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort { _, _, _ -> Result.success(Unit) },
        ioDispatcher = Dispatchers.IO,
    )

// ---------- Settings-side fakes used by chat tests ----------

/** Flow-backed [GetSettingsUseCase] fake for chat tests (ENC-28). */
class FakeChatGetSettingsUseCase :
    GetSettingsUseCase(com.browntowndev.enclave.core.testing.FakeSettingsPort()) {
    var flow: Flow<SettingsData> = MutableStateFlow(SettingsData())

    override fun invoke(): Flow<SettingsData> = flow
}

/** Flow-backed [GetDefaultModelsUseCase] fake for chat tests (ENC-28). */
class FakeChatGetDefaultModelsUseCase : GetDefaultModelsUseCase {
    var flow: Flow<List<com.browntowndev.enclave.domain.model.config.DefaultModelAssignment>> =
        MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<com.browntowndev.enclave.domain.model.config.DefaultModelAssignment>> = flow
}

/** Recording clear-default fake for chat tests (ENC-28). */
class FakeChatClearDefaultModelUseCase :
    com.browntowndev.enclave.application.usecase.byok.ClearDefaultModelUseCase(FakeDefaultModelPort()) {
    val calls = mutableListOf<ModelType>()

    override suspend fun invoke(modelType: ModelType) {
        calls += modelType
    }
}

/** Dummy [GetTtsProvidersUseCase] for super-graphs (ENC-28). */
class FakeChatGetTtsProvidersUseCase : GetTtsProvidersUseCase(FakeTtsProviderPort()) {
    var flow: Flow<List<com.browntowndev.enclave.domain.model.config.TtsProviderAsset>> = MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<com.browntowndev.enclave.domain.model.config.TtsProviderAsset>> = flow
}

/** Dummy [GetLiveVoiceProvidersUseCase] for super-graphs (ENC-28). */
class FakeChatGetLiveVoiceProvidersUseCase : GetLiveVoiceProvidersUseCase(FakeLiveVoiceProviderRepository()) {
    var flow: Flow<List<com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset>> =
        MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset>> = flow
}

/** Recording [ResolveAssignedModelSelectionUseCase] fake for chat tests (ENC-28). */
class FakeResolveAssignedModelSelectionUseCase :
    ResolveAssignedModelSelectionUseCase(
        FakeChatGetDefaultModelsUseCase(),
        com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl(
            FakeLocalModelPort(),
        ),
        com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl(
            FakeApiModelPort(),
        ),
        FakeChatGetTtsProvidersUseCase(),
        FakeChatGetLiveVoiceProvidersUseCase(),
    ) {
    var result: ResolvedAssignedModelSelection? = null
    val calls = mutableListOf<ModelType>()

    override suspend fun invoke(modelType: ModelType): ResolvedAssignedModelSelection? {
        calls += modelType
        return result
    }
}

/** [SettingsAssignmentUseCases] fake for chat tests (ENC-28). */
class FakeChatSettingsAssignmentUseCases(
    override val getDefaultModels: FakeChatGetDefaultModelsUseCase = FakeChatGetDefaultModelsUseCase(),
    override val setDefaultModel: com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase =
        com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase(),
    override val clearDefaultModel: FakeChatClearDefaultModelUseCase = FakeChatClearDefaultModelUseCase(),
    override val resolveAssignedModelSelection: FakeResolveAssignedModelSelectionUseCase =
        FakeResolveAssignedModelSelectionUseCase(),
    enabledModelsPort: FakeEnabledModelsPort = FakeEnabledModelsPort(),
    defaultModelPort: FakeDefaultModelPort = FakeDefaultModelPort(),
    providedCatalogPort: com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort =
        com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort(),
) : SettingsAssignmentUseCases {
    override val observeEnabledModels = ObserveEnabledModelsUseCase(enabledModelsPort)

    override val setModelEnabled =
        SetModelEnabledUseCase(
            EnabledModelsGuard(enabledModelsPort),
            defaultModelPort,
        )

    override val observeProvidedRoster =
        com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase(
            providedCatalogPort,
            FakeLiveProvidedCatalogPort(initialCatalog = providedCatalogPort.snapshot.value.roster),
        )

    override val observeByokEnabledModels =
        ObserveByokEnabledModelsUseCase(FakeByokEnabledModelsPort())

    override val setByokModelEnabled =
        SetByokModelEnabledUseCase(
            ByokEnabledModelsGuard(FakeByokEnabledModelsPort()),
            defaultModelPort,
            FakeApiModelPort(),
        )

    override val observeLocalEnabledModels =
        ObserveLocalEnabledModelsUseCase(FakeLocalEnabledModelsPort())

    override val setLocalModelEnabled =
        SetLocalModelEnabledUseCase(
            LocalEnabledModelsGuard(FakeLocalEnabledModelsPort()),
            defaultModelPort,
            FakeLocalModelPort(),
        )

    override val observeProvidedMediaEnabledModels =
        ObserveProvidedMediaEnabledModelsUseCase(FakeProvidedMediaEnabledModelsPort())

    override val setProvidedMediaModelEnabled =
        SetProvidedMediaModelEnabledUseCase(FakeProvidedMediaEnabledModelsPort())

    override val observeProvidedMediaCatalog =
        ObserveProvidedMediaCatalogUseCase(
            com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort(),
            com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff(
                com.browntowndev.enclave.core.testing.TestClock(),
            ),
        )
}

/** [SettingsPreferencesUseCases] fake for chat tests: only getSettings is exercised (ENC-28). */
class FakeChatSettingsPreferencesUseCases(
    override val getSettings: FakeChatGetSettingsUseCase = FakeChatGetSettingsUseCase(),
) : SettingsPreferencesUseCases {
    private fun unused(): Nothing = throw UnsupportedOperationException("Not used by chat tests")

    override val updateTheme: com.browntowndev.enclave.application.usecase.settings.UpdateThemeUseCase get() = unused()
    override val updateHapticResponse: com.browntowndev.enclave.application.usecase.settings.UpdateHapticResponseUseCase get() = unused()
    override val updateCustomizationEnabled: com.browntowndev.enclave.application.usecase.settings.UpdateCustomizationEnabledUseCase get() = unused()
    override val updateSelectedPromptOption: com.browntowndev.enclave.application.usecase.settings.UpdateSelectedPromptOptionUseCase get() = unused()
    override val updateCustomPromptText: com.browntowndev.enclave.application.usecase.settings.UpdateCustomPromptTextUseCase get() = unused()
    override val updateAllowMemories: com.browntowndev.enclave.application.usecase.settings.UpdateAllowMemoriesUseCase get() = unused()
    override val updateSearchEnabled: com.browntowndev.enclave.application.usecase.settings.UpdateSearchEnabledUseCase get() = unused()
    override val updateSearchProvider: com.browntowndev.enclave.application.usecase.settings.UpdateSearchProviderUseCase get() = unused()
    override val saveTavilyApiKey: com.browntowndev.enclave.application.usecase.settings.SaveTavilyApiKeyUseCase get() = unused()
    override val clearTavilyApiKey: com.browntowndev.enclave.application.usecase.settings.ClearTavilyApiKeyUseCase get() = unused()
    override val saveExaApiKey: com.browntowndev.enclave.application.usecase.settings.SaveExaApiKeyUseCase get() = unused()
    override val clearExaApiKey: com.browntowndev.enclave.application.usecase.settings.ClearExaApiKeyUseCase get() = unused()
    override val updateXSearchEnabled: com.browntowndev.enclave.application.usecase.settings.UpdateXSearchEnabledUseCase get() = unused()
    override val saveXApiKey: com.browntowndev.enclave.application.usecase.settings.SaveXApiKeyUseCase get() = unused()
    override val clearXApiKey: com.browntowndev.enclave.application.usecase.settings.ClearXApiKeyUseCase get() = unused()
    override val updateShowSearchProviderSwitchAlert: com.browntowndev.enclave.application.usecase.settings.UpdateShowSearchProviderSwitchAlertUseCase get() = unused()
    override val updateBackgroundInferenceEnabled: com.browntowndev.enclave.application.usecase.settings.UpdateBackgroundInferenceEnabledUseCase get() = unused()
    override val updateAutomaticErrorTrackingEnabled: com.browntowndev.enclave.application.usecase.settings.UpdateAutomaticErrorTrackingEnabledUseCase get() = unused()
    override val saveCacMcpPassword: com.browntowndev.enclave.application.usecase.settings.SaveCacMcpPasswordUseCase get() = unused()
    override val clearCacMcpPassword: com.browntowndev.enclave.application.usecase.settings.ClearCacMcpPasswordUseCase get() = unused()
    override val saveCacConfig: com.browntowndev.enclave.application.usecase.settings.SaveCacConfigUseCase get() = unused()
    override val clearCacConfig: com.browntowndev.enclave.application.usecase.settings.ClearCacConfigUseCase get() = unused()
    override val updateTranscriptionMode: com.browntowndev.enclave.application.usecase.settings.UpdateTranscriptionModeUseCase get() = unused()
    override val updateDictationStyle: com.browntowndev.enclave.application.usecase.settings.UpdateDictationStyleUseCase get() = unused()
}

/** [SettingsUseCases] umbrella fake for chat tests (ENC-28). */
class FakeChatSettingsUseCases(
    override val preferences: FakeChatSettingsPreferencesUseCases = FakeChatSettingsPreferencesUseCases(),
    override val assignments: FakeChatSettingsAssignmentUseCases = FakeChatSettingsAssignmentUseCases(),
    override val memories: SettingsMemoriesUseCases =
        com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCasesImpl(FakeMemoriesPort()),
) : SettingsUseCases {
    private fun unused(): Nothing = throw UnsupportedOperationException("Not used by chat tests")

    override val localModels: SettingsLocalModelUseCases get() = unused()
    override val apiProviders: SettingsApiProviderUseCases get() = unused()
    override val deletion: SettingsDeletionUseCases get() = unused()
    override val tts: SettingsTtsUseCases get() = unused()
    override val liveVoice: SettingsLiveVoiceUseCases get() = unused()
    override val media: SettingsMediaUseCases get() = unused()
    override val auth: SettingsAuthUseCases get() = unused()
    override val dataControls: SettingsDataControlsUseCases get() = unused()
}

/**
 * [com.browntowndev.enclave.application.port.repository.UiSelectionPort] wrapper that
 * delegates to [FakeUiSelectionRepository] and records setChatMode calls (ENC-28).
 */
class RecordingUiSelectionRepository(
    private val delegate: FakeUiSelectionRepository = FakeUiSelectionRepository(),
) : com.browntowndev.enclave.application.port.repository.UiSelectionPort by delegate {
    val setChatModeCalls = mutableListOf<com.browntowndev.enclave.domain.model.chat.Mode>()

    override suspend fun setChatMode(mode: com.browntowndev.enclave.domain.model.chat.Mode) {
        setChatModeCalls += mode
        delegate.setChatMode(mode)
    }
}

/**
 * [com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator] subclass that
 * records clearOptimisticUser() calls (replaces the former spyk) (ENC-28).
 */
class RecordingInferenceOrchestrator(
    chatUseCases: ChatUseCases,
    settingsUseCases: SettingsUseCases,
    cancelInferenceUseCase: CancelInferenceUseCase,
    activeChatTurnSnapshotPort: com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort,
    chatRepository: com.browntowndev.enclave.application.port.repository.ChatPort,
    errorHandler: com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler,
    savedStateHandle: androidx.lifecycle.SavedStateHandle,
    pipelineExecutor: PipelineExecutorPort,
    applicationScope: kotlinx.coroutines.CoroutineScope,
    turnSessionRegistry: TurnSessionRegistry = TurnSessionRegistry(),
    steerComposer: com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase =
        com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase.inactive(),
) : com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator(
        chatUseCases = chatUseCases,
        settingsUseCases = settingsUseCases,
        cancelInferenceUseCase = cancelInferenceUseCase,
        activeChatTurnSnapshotUseCase = com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(activeChatTurnSnapshotPort),
        requestTurnCancelUseCase = com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(turnSessionRegistry),
        reconcileDeadTurnsUseCase = com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
            chatRepository,
            turnSessionRegistry,
            com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort(),
            com.browntowndev.enclave.application.usecase.chat.NoopSteerHandoffWriter,
        ),
        errorHandler = errorHandler,
        savedStateHandle = savedStateHandle,
        stopPipelineUseCase = com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(pipelineExecutor),
        applicationScope = applicationScope,
        steerComposer = steerComposer,
    ) {
    var clearOptimisticUserCalls = 0

    override fun clearOptimisticUser() {
        clearOptimisticUserCalls++
        super.clearOptimisticUser()
    }
}

/**
 * [com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator]
 * over the standard fakes (ENC-1357): the one construction turn-end pull
 * tests share instead of hand-rolling the collaborator graph.
 */
fun fakeInferenceOrchestrator(
    chatUseCases: FakeChatUseCases,
    applicationScope: kotlinx.coroutines.CoroutineScope,
    pullCacArtifactsAfterTurnUseCase: com.browntowndev.enclave.application.usecase.cac.PullCacArtifactsAfterTurnUseCase? =
        null,
    settingsUseCases: SettingsUseCases = FakeChatSettingsUseCases(),
    cancelInferenceUseCase: com.browntowndev.enclave.application.usecase.inference.CancelInferenceUseCase =
        FakeCancelInferenceUseCase(),
    reconcileDeadTurnsUseCase: com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase? =
        null,
    errorHandler: com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler =
        FakeViewModelErrorHandler(),
    savedStateHandle: androidx.lifecycle.SavedStateHandle = androidx.lifecycle.SavedStateHandle(),
    turnSessionRegistry: TurnSessionRegistry = TurnSessionRegistry(),
): com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator =
    com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator(
        chatUseCases = chatUseCases,
        settingsUseCases = settingsUseCases,
        cancelInferenceUseCase = cancelInferenceUseCase,
        activeChatTurnSnapshotUseCase =
            com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase(
                FakeActiveChatTurnSnapshotPort(),
            ),
        requestTurnCancelUseCase =
            com.browntowndev.enclave.application.usecase.chat.RequestTurnCancelUseCase(turnSessionRegistry),
        reconcileDeadTurnsUseCase =
            reconcileDeadTurnsUseCase
                ?: com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase(
                    FakeChatPort(),
                    turnSessionRegistry,
                    com.browntowndev.enclave.application.usecase.chat.MemoryTurnSteerPort(),
                    com.browntowndev.enclave.application.usecase.chat.NoopSteerHandoffWriter,
                ),
        errorHandler = errorHandler,
        savedStateHandle = savedStateHandle,
        stopPipelineUseCase =
            com.browntowndev.enclave.application.usecase.inference.StopPipelineUseCase(FakePipelineExecutorPort()),
        applicationScope = applicationScope,
        pullCacArtifactsAfterTurnUseCase =
            pullCacArtifactsAfterTurnUseCase ?: com.browntowndev.enclave.application.usecase.cac.PullCacArtifactsAfterTurnUseCase.inactive(),
    )

// ---------- ChatUseCases bundle fake ----------

/** [ChatUseCases] fake with individually configurable member fakes (ENC-28). */
class FakeChatUseCases(
    override val createChatUseCase: CreateChatUseCase =
        CreateChatUseCase(FakeChatPort(), SystemClock()),
    override val createAssistantPlaceholderUseCase: FakeCreateAssistantPlaceholderUseCase =
        FakeCreateAssistantPlaceholderUseCase(),
    override val submitPromptUseCase: FakeSubmitPromptUseCase = FakeSubmitPromptUseCase(),
    override val mergeDbMessagesWithOptimisticUseCase: MergeDbMessagesWithOptimisticUseCase =
        MergeDbMessagesWithOptimisticUseCase(),
    override val generateChatResponseUseCase: FakeGenerateChatResponseUseCase = FakeGenerateChatResponseUseCase(),
    override val getChatCapablePresetsUseCase: FakeGetChatCapablePresetsUseCase = FakeGetChatCapablePresetsUseCase(),
    override val generateChatTitleUseCase: FakeGenerateChatTitleUseCase = FakeGenerateChatTitleUseCase(),
    override val getChatUseCase: FakeGetChatUseCase = FakeGetChatUseCase(),
    override val listenToSpeechUseCase: ListenToSpeechUseCase = FakeListenToSpeechUseCase(),
    override val mergeMessagesUseCase: MergeMessagesUseCase = MergeMessagesUseCase(),
    override val processFileAttachmentUseCase: FakeProcessFileAttachmentUseCase = FakeProcessFileAttachmentUseCase(),
) : ChatUseCases
