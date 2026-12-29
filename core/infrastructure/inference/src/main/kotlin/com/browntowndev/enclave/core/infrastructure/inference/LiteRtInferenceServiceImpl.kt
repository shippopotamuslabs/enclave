package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurnsProvider
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn

// ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
class LiteRtInferenceServiceImpl
    @Inject
    constructor(
        private val conversationManager: ConversationManagerPort,
        private val nativeToolTurnsProvider: CompletedNativeToolTurnsProvider,
        private val processThinkingTokens: ProcessThinkingTokensUseCase,
        private val toolExecutionEventPort: ToolExecutionEventPort,
        private val modelType: ModelType,
        private val loggingPort: LoggingPort,
        private val telemetrySupport: InferenceTelemetrySupport? = null,
    ) : LlmInferencePort {
        private var steerFeed: CloudTurnSteerFeed? = null
        private var emitSteerOutcome: EmitOperationOutcomeUseCase? = null
        private val toolEventForwarder =
            LiteRtToolEventForwarder(toolExecutionEventPort = toolExecutionEventPort, loggingPort = loggingPort)
        private val turnRunner: LiteRtTurnRunner
            get() =
                LiteRtTurnRunner(
                    conversationManager = conversationManager,
                    nativeToolTurnsProvider = nativeToolTurnsProvider,
                    processThinkingTokens = processThinkingTokens,
                    loggingPort = loggingPort,
                    telemetrySupport = telemetrySupport,
                    steerFeed = steerFeed,
                    emitOperationOutcome = emitSteerOutcome,
                )

        internal fun bindSteer(
            feed: CloudTurnSteerFeed,
            emitOperationOutcome: EmitOperationOutcomeUseCase,
        ) {
            steerFeed = feed
            emitSteerOutcome = emitOperationOutcome
        }

        override fun sendPrompt(
            prompt: String,
            closeConversation: Boolean,
        ): Flow<InferenceEvent> =
            sendPrompt(
                prompt = prompt,
                options = GenerationOptions(reasoningBudget = 0, modelType = modelType),
                closeConversation = closeConversation,
            )

        override suspend fun closeSession() {
            conversationManager.closeConversation()
            conversationManager.closeEngine()
        }

        override suspend fun setHistory(messages: List<DomainChatMessage>) {
            conversationManager.setHistory(messages)
        }

        override fun sendPrompt(
            prompt: String,
            options: GenerationOptions,
            closeConversation: Boolean,
        ): Flow<InferenceEvent> =
            channelFlow {
                val requestId = conversationManager.beginGenerationRequest()
                val targetModelType = options.modelType ?: ModelType.DEFAULT
                val state = LiteRtTurnState()
                val eventJob =
                    toolEventForwarder.forwardToolExecutionEvents(
                        scope = this,
                        options = options,
                        targetModelType = targetModelType,
                    )
                try {
                    turnRunner.attemptLiteRtInference(
                        scope = this,
                        prompt = prompt,
                        options = options,
                        targetModelType = targetModelType,
                        state = state,
                        retryOnFail = true,
                    )
                } finally {
                    eventJob.cancel()
                    conversationManager.endGenerationRequest(requestId)
                    if (closeConversation) {
                        conversationManager.closeConversation()
                    }
                }
            }.flowOn(Dispatchers.Default)

    }
