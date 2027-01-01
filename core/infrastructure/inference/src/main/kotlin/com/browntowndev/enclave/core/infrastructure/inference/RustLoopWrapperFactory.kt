package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.chat.RollingSummarizer
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.library.BuildLivingDocumentEditContextUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveCompactionSummaryModelUseCase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import com.browntowndev.enclave.domain.util.SystemClock
import javax.inject.Provider

/**
 * The [RustLoopInferenceService] wiring [RustLoopWrapperFactory] needs that
 * does not come from the API client providers: the agent-loop ports and the
 * per-turn collaborators the wrapper is constructed with. Grouped so the
 * factory's own constructor stays small; [InferenceFactoryImpl] fills it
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
    val entitlementPort: EntitlementPort,
    val turnSessionRegistry: TurnSessionRegistry,
    val buildLivingDocumentEditContext: BuildLivingDocumentEditContextUseCase,
)

/**
 * Generic Rust-loop wrapping (ENC-795), shared by every path that drives a
 * [RustCompatibleInferenceService] through sendPrompt: the vaulted-proxy
 * API service and the on-device Llama service alike. Owns
 * the wrap so neither path's builder has to.
 */
internal class RustLoopWrapperFactory(
    private val telemetry: Telemetry,
    private val wiring: RustLoopWiring,
    // ENC-1474: clock required in collaborators, defaulted only here at the
    // composition point and forwarded explicitly to the coordinator.
    private val clock: Clock = SystemClock(),
) {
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
                provider = provider,
                modelType = modelType,
                inferenceFactoryProvider = wiring.inferenceFactoryProvider,
                rollingSummarizer = RollingSummarizer(JTokkitTokenCounter),
                resolveCompactionSummaryModel =
                    ResolveCompactionSummaryModelUseCase(wiring.activeModelProvider, JTokkitTokenCounter),
                committedInferencePrompts = wiring.committedInferencePrompts,
                committedInferenceTranscripts = wiring.committedInferenceTranscripts,
                deviceEnvironmentRepository = wiring.deviceEnvironmentRepository,
                searchToolsHostCoordinator =
                    SearchToolsHostCoordinator(
                        embeddingEngine = wiring.embeddingEnginePort,
                        toolSearchResolver = wiring.toolSearchResolverPort,
                        embeddingCache = wiring.toolSearchEmbeddingCache,
                        telemetry = telemetry,
                        clock = clock,
                    ),
                monotonicToolActivation = wiring.monotonicToolActivation,
                compactionSummarizer = wiring.compactionSummarizer,
                deviceMemoryProbe = wiring.deviceMemoryProbe,
                outboundToolConfirmationPort = wiring.outboundToolConfirmationPort,
                cacCodingGateWiring =
                    CacCodingGateWiring(
                        lifecycle = wiring.cacSessionLifecyclePort,
                        entitlementPort = wiring.entitlementPort,
                        livingDocumentEditContext = { chatId -> wiring.buildLivingDocumentEditContext.invoke(chatId) },
                    ),
                telemetry = telemetry,
                turnSessionRegistry =
                    if (service is ProvidedProxyInferenceServiceBase) {
                        wiring.turnSessionRegistry
                    } else {
                        null
                    },
            )
        } else {
            service
        }
}
