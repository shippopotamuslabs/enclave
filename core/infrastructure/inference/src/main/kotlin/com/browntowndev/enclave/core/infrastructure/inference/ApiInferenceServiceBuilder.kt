package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import java.security.MessageDigest
import javax.inject.Provider

private typealias ServiceIdentity = InferenceFactoryImpl.ServiceIdentity
private typealias OpenRouterRoutingIdentity = InferenceFactoryImpl.OpenRouterRoutingIdentity

/**
 * The [RustLoopInferenceService] wiring [ApiInferenceServiceBuilder] needs
 * that does not come from the API client providers: the agent-loop ports and
 * the per-turn collaborators the wrapper is constructed with. Grouped so the
 * builder's own constructor stays small; [InferenceFactoryImpl] fills it
 * from its injected ports.
 */
internal data class RustLoopWiring(
    val agentLoopPort: AgentLoopPort,
    val toolExecutorPort: ToolExecutorPort,
    val inferenceFactoryProvider: Provider<InferenceFactoryPort>,
    val activeModelProvider: ActiveModelProviderPort,
    val committedInferencePrompts: CommittedInferencePromptPort,
    val committedInferenceTranscripts: CommittedInferenceTranscriptPort,
    val deviceEnvironmentRepository: DeviceEnvironmentPort,
    val embeddingEnginePort: EmbeddingEnginePort,
    val toolSearchResolverPort: ToolSearchResolverPort,
    val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort,
    val monotonicToolActivation: MonotonicToolActivationPort,
    val compactionSummarizer: CompactionSummarizerPort,
    val deviceMemoryProbe: DeviceMemoryProbePort,
    val outboundToolConfirmationPort: OutboundToolConfirmationPort,
    val cacSessionLifecyclePort: CacSessionLifecyclePort,
)

/**
 * API (BYOK cloud) service construction for [InferenceFactoryImpl]:
 * uncached SDK service builds, the Rust-loop wrap, API service identity,
 * and request-header construction. Extracted verbatim from
 * InferenceFactoryImpl (ENC-795); the active-service cache and its lock
 * stay in the factory.
 */
internal class ApiInferenceServiceBuilder(
    private val openAiClientProvider: OpenAiClientProviderPort,
    private val anthropicClientProvider: AnthropicClientProviderPort,
    private val googleGenAiClientProvider: GoogleGenAiClientProviderPort,
    private val loggingPort: LoggingPort,
    private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport,
    private val telemetryEventPort: TelemetryEventPort,
    private val openRouterAppInfo: OpenRouterAppInfo,
    private val decryptBytesProvider: () -> ((ByteArray) -> ByteArray?)?,
    private val wiring: RustLoopWiring,
) {
    private companion object {
        const val GEMINI_API_VERSION = "v1alpha"
        const val HTTP_HEADER_ASCII_MIN = 32
        const val HTTP_HEADER_ASCII_MAX = 126
        const val OPENROUTER_TITLE_MAX_LENGTH = 128
    }

    fun buildUncachedApiService(
        apiConfig: ApiModelConfiguration,
        apiCreds: ApiCredentials,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
        modelType: ModelType,
    ): LlmInferencePort =
        ApiInferenceServiceFactory.buildUncachedService(
            apiConfig = apiConfig,
            apiCreds = apiCreds,
            apiKey = apiKey,
            requestHeaders = requestHeaders,
            resolvedBaseUrl = resolvedBaseUrl,
            modelType = modelType,
            openAiClientProvider = openAiClientProvider,
            anthropicClientProvider = anthropicClientProvider,
            googleGenAiClientProvider = googleGenAiClientProvider,
            loggingPort = loggingPort,
            toolEnvelopeParserPort = toolEnvelopeParserPort,
            toolStreamGatePort = toolStreamGatePort,
            telemetrySupport = telemetrySupport,
            telemetryEventPort = telemetryEventPort,
            decryptBytes = decryptBytesProvider(),
        )

    fun wrapWithRustLoop(
        service: LlmInferencePort,
        provider: String,
        modelType: ModelType,
    ): LlmInferencePort =
        if (service is RustCompatibleInferenceService) {
            RustLoopInferenceService(
                inner = service,
                agentLoopPort = wiring.agentLoopPort,
                toolExecutor = wiring.toolExecutorPort,
                loggingPort = loggingPort,
                provider = provider,
                modelType = modelType,
                inferenceFactoryProvider = wiring.inferenceFactoryProvider,
                rollingSummarizer = RollingSummarizer(JTokkitTokenCounter),
                resolveCompactionSummaryModel =
                    ResolveCompactionSummaryModelUseCase(wiring.activeModelProvider, JTokkitTokenCounter),
                committedInferencePrompts = wiring.committedInferencePrompts,
                committedInferenceTranscripts = wiring.committedInferenceTranscripts,
                telemetryEventPort = telemetryEventPort,
                deviceEnvironmentRepository = wiring.deviceEnvironmentRepository,
                searchToolsHostCoordinator =
                    SearchToolsHostCoordinator(
                        embeddingEngine = wiring.embeddingEnginePort,
                        toolSearchResolver = wiring.toolSearchResolverPort,
                        embeddingCache = wiring.toolSearchEmbeddingCache,
                    ),
                monotonicToolActivation = wiring.monotonicToolActivation,
                compactionSummarizer = wiring.compactionSummarizer,
                deviceMemoryProbe = wiring.deviceMemoryProbe,
                outboundToolConfirmationPort = wiring.outboundToolConfirmationPort,
                cacSessionLifecycle = wiring.cacSessionLifecyclePort,
            )
        } else {
            service
        }

    fun createApiIdentity(
        modelType: ModelType,
        apiConfig: ApiModelConfiguration,
        apiCredentials: ApiCredentials,
        apiKey: String,
        requestHeaders: Map<String, String>,
        resolvedBaseUrl: String?,
    ): ServiceIdentity.Api =
        ServiceIdentity.Api(
            modelType = modelType,
            configId = apiConfig.id,
            credentialsId = apiCredentials.id,
            provider = apiCredentials.provider,
            modelId = apiConfig.modelId,
            baseUrl = resolvedBaseUrl,
            reasoningEffort = apiConfig.reasoningEffort?.wireValue,
            openRouterRouting =
                OpenRouterRoutingIdentity(
                    providerSort = apiConfig.openRouterRouting.providerSort.wireValue,
                    allowFallbacks = apiConfig.openRouterRouting.allowFallbacks,
                    requireParameters = apiConfig.openRouterRouting.requireParameters,
                    dataCollectionPolicy = apiConfig.openRouterRouting.dataCollectionPolicy.wireValue,
                    zeroDataRetention = apiConfig.openRouterRouting.zeroDataRetention,
                    preferredProvider = apiConfig.openRouterRouting.preferredProvider,
                ),
            googleApiVersion =
                if (apiCredentials.provider == ApiProvider.GOOGLE) {
                    GEMINI_API_VERSION
                } else {
                    null
                },
            headersHash =
                requestHeaders.entries
                    .sortedBy { it.key.lowercase() }
                    .joinToString(separator = ",") { (key, value) -> "$key=$value" }
                    .sha256Hex(),
            apiKeyHash = apiKey.sha256Hex(),
        )

    fun String.sha256Hex(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun buildRequestHeaders(
        provider: ApiProvider,
        customHeaders: Map<String, String>,
    ): Map<String, String> {
        val normalizedCustomHeaders =
            customHeaders
                .filterValues { it.isNotBlank() }
        if (provider != ApiProvider.OPENROUTER) {
            return normalizedCustomHeaders
        }

        val openRouterDefaults =
            mapOf(
                "HTTP-Referer" to "android-app://${openRouterAppInfo.packageName}",
                "X-OpenRouter-Title" to openRouterAppTitle(),
            )
        return openRouterDefaults + normalizedCustomHeaders
    }

    fun openRouterAppTitle(): String {
        val ascii =
            openRouterAppInfo.label
                .map { character ->
                    if (character.code in HTTP_HEADER_ASCII_MIN..HTTP_HEADER_ASCII_MAX) character else '?'
                }.joinToString("")
                .trim()
                .take(OPENROUTER_TITLE_MAX_LENGTH)
        return ascii.ifBlank { "Enclave" }
    }
}
