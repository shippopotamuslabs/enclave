package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurnsProvider
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Provider

/**
 * Local (on-device) service construction for [InferenceFactoryImpl]
 * (ENC-917): owns building the raw llama service and its Rust-loop wrapping,
 * with the former non-gguf LiteRT fallback kept unwrapped exactly as the
 * in-factory `createLocalService` built it. Extracted verbatim from
 * [InferenceFactoryImpl]; slot/override resolution and cache rules stay in
 * [LocalInferenceServiceResolver].
 */
@Suppress("LongParameterList")
internal class LocalLlamaInferenceServiceFactory(
    private val llamaChatSessionManagerProvider: Provider<LlamaChatSessionManager>,
    private val conversationManagerProvider: Provider<ConversationManagerPort>,
    private val processThinkingTokens: ProcessThinkingTokensUseCase,
    private val loggingPort: LoggingPort,
    private val localModelRepository: LocalModelPort,
    private val activeModelProvider: ActiveModelProviderPort,
    private val llamaInferenceFiles: LlamaInferenceFiles,
    private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport,
    private val toolExecutionEventPort: ToolExecutionEventPort,
    private val modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
    private val turnSessionRegistry: TurnSessionRegistry,
    private val rustLoopWrapperFactory: RustLoopWrapperFactory,
    private val emitOperationOutcome: EmitOperationOutcomeUseCase,
) {
    fun createLocalService(
        extension: String,
        modelType: ModelType,
    ): LlmInferencePort =
        when (extension) {
            "gguf" -> {
                rustLoopWrapperFactory.wrapWithRustLoop(
                    service =
                        LlamaInferenceServiceImpl(
                            sessionManager = llamaChatSessionManagerProvider.get(),
                            processThinkingTokens = processThinkingTokens,
                            loggingPort = loggingPort,
                            localModelRepository = localModelRepository,
                            activeModelProvider = activeModelProvider,
                            files = llamaInferenceFiles,
                            modelType = modelType,
                            toolEnvelopeParserPort = toolEnvelopeParserPort,
                            toolStreamGatePort = toolStreamGatePort,
                            telemetrySupport = telemetrySupport,
                            modelIntegrityVerifier = modelIntegrityVerifier,
                            turnSteerFeed = CloudTurnSteerFeed(turnSessionRegistry),
                            emitOperationOutcome = emitOperationOutcome,
                        ),
                    provider = "LLAMA",
                    modelType = modelType,
                )
            }
            else -> {
                // ENC-1242: the LiteRT manager must also expose its completed native
                // tool turns; a wrong manager type fails here at wiring time.
                val manager = conversationManagerProvider.get()
                LiteRtInferenceServiceImpl(
                    conversationManager = manager,
                    nativeToolTurnsProvider = manager as CompletedNativeToolTurnsProvider,
                    loggingPort = loggingPort,
                    processThinkingTokens = processThinkingTokens,
                    toolExecutionEventPort = toolExecutionEventPort,
                    modelType = modelType,
                    telemetrySupport = telemetrySupport,
                ).also { service ->
                    service.bindSteer(
                        feed = CloudTurnSteerFeed(turnSessionRegistry),
                        emitOperationOutcome = emitOperationOutcome,
                    )
                }
            }
        }
}
