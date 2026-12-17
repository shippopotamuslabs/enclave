package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.inference.ToolEnvelopeParserPort
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
class GoogleInferenceServiceImpl(
    private val sdkClient: GoogleGenAiSdkClient,
    private val modelId: String,
    private val modelType: ModelType,
    override val baseUrl: String? = null,
    private val loggingPort: LoggingPort,
    private val toolEnvelopeParserPort: ToolEnvelopeParserPort,
    @Suppress("UnusedPrivateProperty") // Injected for mutation tests; streaming holdback lives in core/agent.
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetrySupport: InferenceTelemetrySupport? = null,
    private val telemetryEventPort: TelemetryEventPort? = null,
    private val decryptBytes: ((ByteArray) -> ByteArray?)? = null,
) : RustCompatibleInferenceService {
    companion object {

        private const val TAG = "GoogleInferenceService"
    }

    private var appendOnlyContext: ProviderAppendOnlyContext? = null

    internal fun appendOnlyContextForTests(): ProviderAppendOnlyContext? = appendOnlyContext

    @Volatile
    private var activeToolNames: List<String> = emptyList()

    private val promptCacheSession =
        GooglePromptCacheSession(
            modelId = modelId,
            sdkClient = sdkClient,
            loggingPort = loggingPort,
            tag = TAG,
        )

    private val singleTurnHost =
        object : GoogleSingleTurnHost {
            override val sdkClient get() = this@GoogleInferenceServiceImpl.sdkClient
            override val modelId get() = this@GoogleInferenceServiceImpl.modelId
            override val modelType get() = this@GoogleInferenceServiceImpl.modelType
            override val baseUrl get() = this@GoogleInferenceServiceImpl.baseUrl
            override val loggingPort get() = this@GoogleInferenceServiceImpl.loggingPort
            override val toolEnvelopeParserPort get() = this@GoogleInferenceServiceImpl.toolEnvelopeParserPort
            override val telemetrySupport get() = this@GoogleInferenceServiceImpl.telemetrySupport
            override val telemetryEventPort get() = this@GoogleInferenceServiceImpl.telemetryEventPort
            override val decryptBytes get() = this@GoogleInferenceServiceImpl.decryptBytes
            override val promptCacheSession get() = this@GoogleInferenceServiceImpl.promptCacheSession
            override var appendOnlyContext: ProviderAppendOnlyContext?
                get() = this@GoogleInferenceServiceImpl.appendOnlyContext
                set(value) {
                    this@GoogleInferenceServiceImpl.appendOnlyContext = value
                }
            override var activeToolNames: List<String>
                get() = this@GoogleInferenceServiceImpl.activeToolNames
                set(value) {
                    this@GoogleInferenceServiceImpl.activeToolNames = value
                }
        }

    private val singleTurn = GoogleSdkSingleTurn(singleTurnHost)

    override fun sendPrompt(
        prompt: String,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; all Google services are wrapped by RustLoopInferenceService")

    override fun sendPrompt(
        prompt: String,
        options: GenerationOptions,
        closeConversation: Boolean,
    ): Flow<InferenceEvent> = error("sendPrompt not supported; all Google services are wrapped by RustLoopInferenceService")

    override suspend fun setHistory(messages: List<ChatMessage>) {
        resetAppendOnlyForNewPrompt()
    }

    internal fun clearAppendOnlyOnRustCompactionBoundary(revisionAfter: Long? = null) {
        appendOnlyContext?.clearOnRustCompactionBoundary(revisionAfter)
    }

    @Suppress("UnusedParameter")
    internal fun resetAppendOnlyForNewPrompt(chatId: ChatId? = null) {
        appendOnlyContext?.invalidate()
        appendOnlyContext = null
    }

    override suspend fun closeSession() {
        promptCacheSession.close()
        appendOnlyContext?.invalidate()
        appendOnlyContext = null
    }

    override suspend fun completeSingleTurn(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        options: GenerationOptions,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult =
        singleTurn.completeSingleTurn(
            sessionMessages,
            systemPrompt,
            contextSidecars,
            availableTools,
            allowToolCall,
            onTextToken,
            onThinkingToken,
            options,
            onLifecycleEvent,
        )


}
