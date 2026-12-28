package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ConversationBenchmarkSnapshot
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.ConversationResponse
import com.browntowndev.enclave.application.port.inference.ConversationTelemetryContext
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurn
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurnsProvider
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationCancellationGate
import com.browntowndev.enclave.core.infrastructure.inference.conversation.NativeToolTurnRecorder
import com.browntowndev.enclave.core.infrastructure.inference.fal.FalService
import com.browntowndev.enclave.core.infrastructure.inference.media.ProvidedMediaClient
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.ProviderCostEstimator
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.ProviderTelemetryNormalizer
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.SavedApiModelPricingEstimator
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TelemetryClientBuildProvider
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TokenCounts
import com.browntowndev.enclave.domain.model.inference.AgentLoopSessionContext
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient

/**
 * Hand-written fakes for feature/inference tests (ENC-28). Owned ports and
 * owned concrete collaborators live here; raw third-party SDK types
 * (OpenAI/Anthropic/Google genai/OkHttp) stay MockK in the files that need
 * them under a ForbiddenMockKInTests suppression, per contracts.
 */

/** Recording subclass fake for the owned [FalService]. */
open class FakeFalService : FalService(OkHttpClient()) {
    var downloadBytesResult: ByteArray = ByteArray(0)
    var resolveMediaBytesResult: ByteArray = ByteArray(0)
    var failure: Throwable? = null
    val downloadBytesCalls = mutableListOf<String>()

    override suspend fun downloadBytes(url: String): ByteArray {
        downloadBytesCalls += url
        failure?.let { throw it }
        return downloadBytesResult
    }

    override suspend fun resolveMediaBytes(url: String): ByteArray = resolveMediaBytesResult

    var mediaUrlsOverride: List<String>? = null
    var primaryMediaUrlsOverride: List<String>? = null
    var primaryVideoUrlsOverride: List<String>? = null

    override fun mediaUrls(
        response: JsonObject,
        outputSchema: com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema?,
    ): List<String> = mediaUrlsOverride ?: super.mediaUrls(response, outputSchema)

    override fun primaryMediaUrls(
        response: JsonObject,
        outputSchema: com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema?,
    ): List<String> = primaryMediaUrlsOverride ?: super.primaryMediaUrls(response, outputSchema)

    override fun primaryVideoUrls(
        response: JsonObject,
        outputSchema: com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema?,
    ): List<String> = primaryVideoUrlsOverride ?: super.primaryVideoUrls(response, outputSchema)
}

/** Subclass fake for [ProvidedMediaClient]: records calls, returns [result] or throws [failure]. */
open class FakeProvidedMediaClient :
    ProvidedMediaClient(
        tokenPort =
            com.browntowndev.enclave.application.port.inference
                .ProvidedInferenceTokenPort { "test-token" },
        endpointsPort =
            com.browntowndev.enclave.application.port.inference
                .ProvidedEndpointsPort { "https://functions.test/$it" },
        loggingPort =
            com.browntowndev.enclave.core.testing
                .FakeLoggingPort(),
        okHttpClient = OkHttpClient(),
        entitlementPort = com.browntowndev.enclave.core.testing.FakeEntitlementPort(),
    ) {
    data class Call(
        val functionName: String,
        val body: JsonObject,
    )

    val calls = mutableListOf<Call>()
    var result: JsonObject = JsonObject(emptyMap())
    var failure: Throwable? = null

    override suspend fun postResult(
        functionName: String,
        body: JsonObject,
    ): JsonObject {
        calls += Call(functionName, body)
        failure?.let { throw it }
        return result
    }
}

/**
 * Recording subclass fake for [InferenceTelemetrySupport]: every builder is
 * knob-driven so capture tests assert on the support's outputs, not stubs.
 * Set a fixed result or supply a builder that derives [TurnTelemetry] from the
 * recorded arguments.
 */
class FakeInferenceTelemetrySupport :
    InferenceTelemetrySupport(
        ProviderTelemetryNormalizer(ProviderCostEstimator(SavedApiModelPricingEstimator())),
        TelemetryClientBuildProvider(testTelemetryClientBuild()),
    ) {
    data class OpenAiTelemetryCall(
        val context: CaptureContext,
        val providerLabel: String,
        val modelId: String,
        val modelLabel: String,
        val inputTokens: Int?,
        val outputTokens: Int?,
        val reasoningTokens: Int?,
        val cacheReadInputTokens: Int?,
        val cacheWriteInputTokens: Int?,
        val costUsd: java.math.BigDecimal? = null,
        val savedPricing: com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing? = null,
    )

    data class AnthropicTelemetryCall(
        val context: CaptureContext,
        val providerLabel: String,
        val modelId: String,
        val modelLabel: String,
        val inputTokens: Int?,
        val outputTokens: Int?,
        val reasoningTokens: Int?,
        val cacheCreationInputTokens: Int?,
        val cacheReadInputTokens: Int?,
        val savedPricing: com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing? = null,
    )

    data class LocalTelemetryCall(
        val context: CaptureContext,
        val providerLabel: String,
        val modelLabel: String,
        val outputTokens: Int?,
        val inputTokens: Int?,
        val cacheReadInputTokens: Int?,
        val reasoningTokens: Int?,
    )

    var captureContextResult: CaptureContext? = null
    val captureContextCalls = mutableListOf<GenerationOptions>()

    var openAiTelemetryResult: TurnTelemetry? = null
    var openAiTelemetryBuilder: ((OpenAiTelemetryCall) -> TurnTelemetry)? = null
    val openAiCalls = mutableListOf<OpenAiTelemetryCall>()

    var anthropicTelemetryResult: TurnTelemetry? = null
    var anthropicTelemetryBuilder: ((AnthropicTelemetryCall) -> TurnTelemetry)? = null
    val anthropicCalls = mutableListOf<AnthropicTelemetryCall>()

    var localTelemetryResult: TurnTelemetry? = null
    var localTelemetryBuilder: ((LocalTelemetryCall) -> TurnTelemetry)? = null
    val localCalls = mutableListOf<LocalTelemetryCall>()

    val emitCapturedCalls = mutableListOf<Pair<TurnTelemetry?, ModelType>>()

    override fun captureContext(options: GenerationOptions): CaptureContext? {
        captureContextCalls += options
        return captureContextResult
    }

    override suspend fun emitCaptured(
        telemetry: TurnTelemetry?,
        modelType: ModelType,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        emitCapturedCalls += telemetry to modelType
        if (telemetry != null) emit(InferenceEvent.TelemetryCaptured(telemetry, modelType))
    }

    override fun openAiTurnTelemetry(
        context: CaptureContext,
        providerLabel: String,
        modelId: String,
        modelLabel: String,
        timing: InferenceTurnTiming,
        inputTokens: Int?,
        outputTokens: Int?,
        reasoningTokens: Int?,
        cacheReadInputTokens: Int?,
        cacheWriteInputTokens: Int?,
        costUsd: java.math.BigDecimal?,
        savedPricing: com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing?,
    ): TurnTelemetry {
        val call =
            OpenAiTelemetryCall(
                context = context,
                providerLabel = providerLabel,
                modelId = modelId,
                modelLabel = modelLabel,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                reasoningTokens = reasoningTokens,
                cacheReadInputTokens = cacheReadInputTokens,
                cacheWriteInputTokens = cacheWriteInputTokens,
                costUsd = costUsd,
                savedPricing = savedPricing,
            )
        openAiCalls += call
        return openAiTelemetryBuilder?.invoke(call)
            ?: openAiTelemetryResult
            ?: error("FakeInferenceTelemetrySupport.openAiTelemetryResult not set")
    }

    override fun anthropicTurnTelemetry(
        context: CaptureContext,
        providerLabel: String,
        modelId: String,
        modelLabel: String,
        timing: InferenceTurnTiming,
        inputTokens: Int?,
        outputTokens: Int?,
        reasoningTokens: Int?,
        cacheCreationInputTokens: Int?,
        cacheReadInputTokens: Int?,
        savedPricing: com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing?,
    ): TurnTelemetry {
        val call =
            AnthropicTelemetryCall(
                context = context,
                providerLabel = providerLabel,
                modelId = modelId,
                modelLabel = modelLabel,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                reasoningTokens = reasoningTokens,
                cacheCreationInputTokens = cacheCreationInputTokens,
                cacheReadInputTokens = cacheReadInputTokens,
                savedPricing = savedPricing,
            )
        anthropicCalls += call
        return anthropicTelemetryBuilder?.invoke(call)
            ?: anthropicTelemetryResult
            ?: error("FakeInferenceTelemetrySupport.anthropicTelemetryResult not set")
    }

    override fun localTurnTelemetry(
        context: CaptureContext,
        providerLabel: String,
        modelLabel: String,
        timing: InferenceTurnTiming,
        tokens: TokenCounts,
    ): TurnTelemetry {
        val call =
            LocalTelemetryCall(
                context = context,
                providerLabel = providerLabel,
                modelLabel = modelLabel,
                outputTokens = tokens.outputTokens,
                inputTokens = tokens.inputTokens,
                cacheReadInputTokens = tokens.cacheReadInputTokens,
                reasoningTokens = tokens.reasoningTokens,
            )
        localCalls += call
        return localTelemetryBuilder?.invoke(call)
            ?: localTelemetryResult
            ?: error("FakeInferenceTelemetrySupport.localTelemetryResult not set")
    }
}

/** Fake inference lock (same semantics as the feature/chat fake). */
class FakeInferenceLockManager : com.browntowndev.enclave.application.usecase.inference.InferenceLockManager {
    override val isInferenceBlocked = kotlinx.coroutines.flow.MutableStateFlow(false)
    var acquireResult = true
    val acquiredTypes = mutableListOf<com.browntowndev.enclave.application.usecase.inference.InferenceType>()
    val releasedTypes = mutableListOf<com.browntowndev.enclave.application.usecase.inference.InferenceType>()
    var forceReleaseCount = 0

    override fun acquireLock(inferenceType: com.browntowndev.enclave.application.usecase.inference.InferenceType): Boolean {
        acquiredTypes += inferenceType
        return acquireResult
    }

    override fun releaseLock(inferenceType: com.browntowndev.enclave.application.usecase.inference.InferenceType) {
        releasedTypes += inferenceType
    }

    override fun forceReleaseOnDeviceLock() {
        forceReleaseCount++
    }
}

/**
 * Subclass fake for the owned [com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager]:
 * all behavior is driven through [engineFake], which records every engine call.
 */
class FakeLlamaChatSessionManager(
    val engineFake: FakeLlamaEnginePort = FakeLlamaEnginePort(),
) : com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager(engineFake)

/** Fake device-environment repository. */
class FakeDeviceEnvironmentRepositoryPort : com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort {
    var wifiConnected = true
    var storageAvailable = true
    var networkAvailable = true

    /** When non-empty, isNetworkAvailable drains this queue before falling back to [networkAvailable]. */
    val networkAvailableSequence = ArrayDeque<Boolean>()

    override suspend fun isWifiConnected(): Boolean = wifiConnected

    override suspend fun hasRequiredStorage(requiredBytes: Long): Boolean = storageAvailable

    override suspend fun isNetworkAvailable(): Boolean =
        if (networkAvailableSequence.isNotEmpty()) networkAvailableSequence.removeFirst() else networkAvailable
}

/**
 * Subclass fake for the open [com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase]:
 * returns [resultOverride] when set, otherwise runs the real parser.
 */
class FakeProcessThinkingTokensUseCase : com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase() {
    var resultOverride: ThinkingState? = null
    var invocationCount = 0

    override fun invoke(
        currentBuffer: String,
        newChunk: String,
        isThinking: Boolean,
        accumulatedThinkingText: String,
        accumulatedVisibleText: String,
    ): ThinkingState {
        invocationCount++
        return resultOverride ?: super.invoke(
            currentBuffer,
            newChunk,
            isThinking,
            accumulatedThinkingText,
            accumulatedVisibleText,
        )
    }
}

/** Fake [com.browntowndev.enclave.application.port.inference.AgentLoopPort]: execute replays [executeFlow]. */
class FakeAgentLoopPort : com.browntowndev.enclave.application.port.inference.AgentLoopPort {
    var executeFlow: kotlinx.coroutines.flow.Flow<com.browntowndev.enclave.application.port.inference.AgentLoopEvent> =
        kotlinx.coroutines.flow.emptyFlow()
    val executeCalls = mutableListOf<List<com.browntowndev.enclave.domain.model.chat.ChatMessage>>()

    override fun execute(
        initialMessages: List<com.browntowndev.enclave.domain.model.chat.ChatMessage>,
        config: com.browntowndev.enclave.domain.model.inference.AgentLoopConfig,
        sessionContext: AgentLoopSessionContext,
        host: com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks,
    ): kotlinx.coroutines.flow.Flow<com.browntowndev.enclave.application.port.inference.AgentLoopEvent> {
        executeCalls += initialMessages
        return executeFlow
    }
}

/** Fake [OnDeviceConversationPort]: sendMessageAsync replays [responseFlow]. */
class FakeLiteRtConversation : OnDeviceConversationPort {
    var responseFlow: kotlinx.coroutines.flow.Flow<ConversationResponse> = kotlinx.coroutines.flow.emptyFlow()
    val responseFlows = ArrayDeque<kotlinx.coroutines.flow.Flow<ConversationResponse>>()
    var benchmarkSnapshot: ConversationBenchmarkSnapshot? = null
    var benchmarkFailure: Throwable? = null
    val sentMessages = mutableListOf<String>()
    val sendMessageCalls = mutableListOf<Pair<String, GenerationOptions?>>()
    var cancelProcessCount = 0
    var benchmarkInfoCount = 0

    override fun sendMessageAsync(
        message: String,
        options: GenerationOptions?,
    ): kotlinx.coroutines.flow.Flow<ConversationResponse> {
        sentMessages += message
        sendMessageCalls += message to options
        return if (responseFlows.isNotEmpty()) responseFlows.removeFirst() else responseFlow
    }

    override fun cancelProcess() {
        cancelProcessCount++
    }

    override fun benchmarkInfo(): ConversationBenchmarkSnapshot? {
        benchmarkInfoCount++
        benchmarkFailure?.let { throw it }
        return benchmarkSnapshot
    }
}

/** Fake [ConversationManagerPort]: hands out [conversation] and records lifecycle calls. */
class FakeConversationManager : ConversationManagerPort, CompletedNativeToolTurnsProvider {
    var conversation: OnDeviceConversationPort = FakeLiteRtConversation()
    var telemetryContextResult: ConversationTelemetryContext =
        ConversationTelemetryContext(history = emptyList(), systemPrompt = "")
    val getConversationCalls = mutableListOf<ModelType>()
    val historyCalls = mutableListOf<List<com.browntowndev.enclave.domain.model.chat.ChatMessage>>()
    var getConversationFailure: Throwable? = null
    var closeEngineFailure: Throwable? = null
    val endedRequestIds = mutableListOf<Int>()
    var closeConversationCount = 0
    var closeEngineCount = 0
    var cancelCurrentGenerationCount = 0
    var cancelProcessCount = 0

    // ENC-1243 review F2: real gate, so latch/epoch semantics cannot drift
    // from production. Recorder reset and call counters stay fake-side.
    private val cancellationGate = ConversationCancellationGate()
    private val nativeToolTurnRecorder = NativeToolTurnRecorder()

    override fun completedNativeToolTurns(): List<CompletedNativeToolTurn> = nativeToolTurnRecorder.snapshot()

    fun recordCompletedNativeToolTurn(toolName: String, argumentsJson: String, resultJson: String) {
        nativeToolTurnRecorder.record(
            CompletedNativeToolTurn(toolName = toolName, argumentsJson = argumentsJson, resultJson = resultJson),
        )
    }

    /** Runs at the start of [setHistory]; tests use it to hold the producer thread at a chosen point. */
    var onSetHistory: (suspend () -> Unit)? = null

    override suspend fun getConversation(
        modelType: ModelType,
        options: GenerationOptions?,
        onLoadingStarted: suspend () -> Unit,
    ): OnDeviceConversationPort {
        getConversationCalls += modelType
        // Mirror production: preparing a conversation clears the cancellation latch.
        cancellationGate.prepareForGetConversation()
        getConversationFailure?.let { throw it }
        return conversation
    }

    override suspend fun closeConversation() {
        closeConversationCount++
    }

    override suspend fun setHistory(messages: List<com.browntowndev.enclave.domain.model.chat.ChatMessage>) {
        onSetHistory?.invoke()
        historyCalls += messages
        // Mirror production: telemetryContext reads the cache setHistory replaced.
        telemetryContextResult = telemetryContextResult.copy(history = messages)
    }

    override fun telemetryContext(): ConversationTelemetryContext = telemetryContextResult

    override suspend fun closeEngine() {
        closeEngineCount++
        closeEngineFailure?.let { throw it }
    }

    override fun beginGenerationRequest(): Int {
        // Mirror production: a new generation starts with an empty turn record.
        nativeToolTurnRecorder.reset()
        return cancellationGate.beginRequest()
    }

    override fun endGenerationRequest(requestId: Int) {
        endedRequestIds += requestId
        cancellationGate.cancelCurrentGenerationIfOwner(requestId)
    }

    override fun isCurrentGenerationCancelled(): Boolean = cancellationGate.isCurrentGenerationCancelled

    override val currentCancellationEpoch: Int
        get() = cancellationGate.cancellationEpoch.get()

    override fun cancelCurrentGeneration() {
        cancelCurrentGenerationCount++
        cancellationGate.cancelCurrentGeneration()
    }

    override fun cancelProcess() {
        cancelProcessCount++
        cancellationGate.cancelProcess()
    }
}

/** Fake [com.browntowndev.enclave.application.port.inference.LlamaEnginePort]: no-op engine with knobs. */
class FakeLlamaEnginePort : com.browntowndev.enclave.application.port.inference.LlamaEnginePort {
    data class GenerateWithOptionsCall(
        val options: GenerationOptions,
        val continuation: Boolean,
        val prevMessageCount: Int,
    )

    var generateFlow: kotlinx.coroutines.flow.Flow<com.browntowndev.enclave.domain.model.inference.GenerationEvent> =
        kotlinx.coroutines.flow.emptyFlow()

    /** Per-call override for [generateWithOptions]; takes precedence over [generateFlow] when set. */
    var generateWithOptionsResult: kotlinx.coroutines.flow.Flow<com.browntowndev.enclave.domain.model.inference.GenerationEvent>? =
        null

    /** Queued flows for successive [generateWithOptions] calls (MockK returnsMany equivalent). */
    val generateWithOptionsResults =
        ArrayDeque<kotlinx.coroutines.flow.Flow<com.browntowndev.enclave.domain.model.inference.GenerationEvent>>()
    var loadedResult = false
    var contextUsageResult = 0
    val initializeCalls = mutableListOf<com.browntowndev.enclave.domain.model.inference.LlamaModelConfig>()
    val startConversationCalls = mutableListOf<String?>()
    val appendedMessages = mutableListOf<com.browntowndev.enclave.domain.model.chat.ChatMessage>()
    val setHistoryCalls = mutableListOf<List<com.browntowndev.enclave.domain.model.chat.ChatMessage>>()
    var generateCallCount = 0
    val generateWithOptionsCalls = mutableListOf<GenerateWithOptionsCall>()
    var stopGenerationCount = 0
    val resetConversationCalls = mutableListOf<String?>()
    var unloadCount = 0

    override suspend fun initialize(config: com.browntowndev.enclave.domain.model.inference.LlamaModelConfig) {
        initializeCalls += config
    }

    override suspend fun startConversation(systemPrompt: String?) {
        startConversationCalls += systemPrompt
    }

    override suspend fun appendMessage(message: com.browntowndev.enclave.domain.model.chat.ChatMessage) {
        appendedMessages += message
    }

    override suspend fun setHistory(messages: List<com.browntowndev.enclave.domain.model.chat.ChatMessage>) {
        setHistoryCalls += messages
    }

    override fun generate(): kotlinx.coroutines.flow.Flow<com.browntowndev.enclave.domain.model.inference.GenerationEvent> {
        generateCallCount++
        return generateFlow
    }

    override fun generateWithOptions(
        options: GenerationOptions,
        continuation: Boolean,
        prevMessageCount: Int,
    ): kotlinx.coroutines.flow.Flow<com.browntowndev.enclave.domain.model.inference.GenerationEvent> {
        generateWithOptionsCalls += GenerateWithOptionsCall(options, continuation, prevMessageCount)
        return when {
            generateWithOptionsResults.isNotEmpty() -> generateWithOptionsResults.removeFirst()
            generateWithOptionsResult != null -> generateWithOptionsResult!!
            else -> generateFlow
        }
    }

    override suspend fun stopGeneration() {
        stopGenerationCount++
    }

    override suspend fun resetConversation(systemPrompt: String?) {
        resetConversationCalls += systemPrompt
    }

    override suspend fun unload() {
        unloadCount++
    }

    override fun isLoaded(): Boolean = loadedResult

    override suspend fun contextUsage(): Int = contextUsageResult
}

/** Fake [com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort]. */
class FakeToolExecutionEventPort : com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort {
    override val events =
        kotlinx.coroutines.flow.MutableSharedFlow<com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent>(
            extraBufferCapacity = 64,
        )
}

/**
 * Delegating fake over [com.browntowndev.enclave.core.testing.FakeDefaultModelPort]
 * that can fail getDefault with [getDefaultFailure] (e.g. an IOException).
 */
class FakeFailingDefaultModelRepository : com.browntowndev.enclave.application.port.repository.DefaultModelPort {
    private val delegate =
        com.browntowndev.enclave.core.testing
            .FakeDefaultModelPort()
    var getDefaultFailure: Throwable? = null

    fun seed(assignment: com.browntowndev.enclave.domain.model.config.DefaultModelAssignment) {
        delegate.seed(assignment)
    }

    fun emitDefaults(assignments: List<com.browntowndev.enclave.domain.model.config.DefaultModelAssignment>) {
        delegate.emitDefaults(assignments)
    }

    override suspend fun getDefault(modelType: ModelType): com.browntowndev.enclave.domain.model.config.DefaultModelAssignment? {
        getDefaultFailure?.let { throw it }
        return delegate.getDefault(modelType)
    }

    override fun observeDefaults(): kotlinx.coroutines.flow.Flow<List<com.browntowndev.enclave.domain.model.config.DefaultModelAssignment>> =
        delegate.observeDefaults()

    override suspend fun setDefault(
        modelType: ModelType,
        target: com.browntowndev.enclave.domain.model.config.DefaultModelTarget,
    ) {
        delegate.setDefault(modelType, target)
    }

    override suspend fun clearDefault(modelType: ModelType) {
        delegate.clearDefault(modelType)
    }
}

/** Fake [com.browntowndev.enclave.application.port.repository.UtilityModelFilePort] with per-type path knobs. */
class FakeUtilityModelFilePort : com.browntowndev.enclave.application.port.repository.UtilityModelFilePort {
    val utilityPaths = mutableMapOf<com.browntowndev.enclave.domain.model.config.UtilityType, com.browntowndev.enclave.domain.model.download.DownloadedModelPath?>()
    var localModelPath: com.browntowndev.enclave.domain.model.download.DownloadedModelPath? = null
    val resolveCalls = mutableListOf<com.browntowndev.enclave.domain.model.config.UtilityType>()

    override suspend fun resolveUtilityModelPath(utilityType: com.browntowndev.enclave.domain.model.config.UtilityType): com.browntowndev.enclave.domain.model.download.DownloadedModelPath? {
        resolveCalls += utilityType
        return utilityPaths[utilityType]
    }

    override suspend fun resolveLocalModelPath(metadata: com.browntowndev.enclave.domain.model.config.LocalModelMetadata): com.browntowndev.enclave.domain.model.download.DownloadedModelPath? =
        localModelPath
}

/** Recording fake for the OkHttp [okhttp3.WebSocket] SDK interface (relay speech tests). */
class RecordingWebSocket : okhttp3.WebSocket {
    val sentTexts = mutableListOf<String>()
    val sentByteStrings = mutableListOf<okio.ByteString>()
    var sendResult = true
    var closeCount = 0
    var cancelCount = 0

    override fun request(): okhttp3.Request =
        okhttp3.Request
            .Builder()
            .url("https://localhost/")
            .build()

    override fun queueSize(): Long = 0L

    override fun send(text: String): Boolean {
        sentTexts += text
        return sendResult
    }

    override fun send(bytes: okio.ByteString): Boolean {
        sentByteStrings += bytes
        return sendResult
    }

    override fun close(
        code: Int,
        reason: String?,
    ): Boolean {
        closeCount++
        return true
    }

    override fun cancel() {
        cancelCount++
    }
}
