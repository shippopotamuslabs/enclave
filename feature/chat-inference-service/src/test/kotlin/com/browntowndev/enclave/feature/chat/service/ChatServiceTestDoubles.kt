package com.browntowndev.enclave.feature.chat.service

import com.browntowndev.enclave.domain.util.SystemClock

import android.content.ContextWrapper
import com.browntowndev.enclave.application.services.chat.DirectChatInferenceExecutor
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeInferenceFactory
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakePromptComposer
import com.browntowndev.enclave.core.testing.FakeSearchIntentClassifier
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

/** One recorded executor invocation (shared by the two executor fakes below). */
data class RecordedExecuteCall(
    val prompt: String,
    val userMessageId: MessageId,
    val assistantMessageId: MessageId,
    val chatId: ChatId,
    val userHasImage: Boolean,
    val modelType: ModelType?,
    val modelOverride: ChatModelOverride?,
    val backgroundInferenceEnabled: Boolean,
)

/** All service calls are recorded here, so the superclass only needs a context with no backing application. */
class FakeChatInferenceServiceStarter : ChatInferenceServiceStarter(ContextWrapper(null), FakeLoggingPort()) {
    data class StartCall(
        val prompt: String,
        val userMessageId: MessageId,
        val assistantMessageId: MessageId,
        val chatId: ChatId,
        val userHasImage: Boolean,
        val modelType: ModelType?,
        val modelOverride: ChatModelOverride?,
    )

    val startCalls = mutableListOf<StartCall>()
    var startFailure: Throwable? = null

    var stopInferenceCount = 0
        private set

    override fun startService(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelType: ModelType,
    ) {
        startCalls += StartCall(prompt, userMessageId, assistantMessageId, chatId, userHasImage, modelType, null)
        startFailure?.let { throw it }
    }

    override fun startServiceWithOverride(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelOverride: ChatModelOverride,
    ) {
        startCalls += StartCall(prompt, userMessageId, assistantMessageId, chatId, userHasImage, null, modelOverride)
        startFailure?.let { throw it }
    }

    override fun stopInference() {
        stopInferenceCount++
    }
}

/** Recording [DirectChatInferenceExecutor] fake (ENC-28), wired with :core:support:testing fakes. */
class FakeDirectChatInferenceExecutor :
    DirectChatInferenceExecutor(
        monotonicToolActivation = FakeMonotonicToolActivationPort(),
        toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
        inferenceFactory = FakeInferenceFactory(),
        activeModelProvider = FakeActiveModelProvider(),
        messageRepository = FakeMessagePort(),
        settingsRepository = FakeSettingsPort(),
        entitlementPort = FakeEntitlementPort(),
        memoriesRepository = FakeMemoriesPort(),
        embeddingEnginePort = FakeEmbeddingEngine(),
        promptComposer = FakePromptComposer(),
        defaultModelRepository = FakeDefaultModelPort(),
        mediaProviderRepository = FakeMediaProviderPort(),
        mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
        getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
        searchIntentClassifier = FakeSearchIntentClassifier(),
        toolExecutor = FakeToolExecutor(),
        ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
        clock = SystemClock(),) {
    val executeCalls = mutableListOf<RecordedExecuteCall>()
    var stopCount = 0
        private set

    override fun execute(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelType: ModelType,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState> {
        executeCalls +=
            RecordedExecuteCall(
                prompt,
                userMessageId,
                assistantMessageId,
                chatId,
                userHasImage,
                modelType,
                null,
                backgroundInferenceEnabled,
            )
        return emptyFlow()
    }

    override fun executeWithOverride(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelOverride: ChatModelOverride,
        resolvedConfiguration: ActiveModelConfiguration,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState> {
        executeCalls +=
            RecordedExecuteCall(
                prompt,
                userMessageId,
                assistantMessageId,
                chatId,
                userHasImage,
                null,
                modelOverride,
                backgroundInferenceEnabled,
            )
        return emptyFlow()
    }

    override fun stop() {
        stopCount++
    }
}

/** Recording [ChatInferenceServiceExecutor] fake (ENC-28). */
class FakeChatInferenceServiceExecutor(
    serviceStarter: FakeChatInferenceServiceStarter,
    loggingPort: LoggingPort,
) : ChatInferenceServiceExecutor(serviceStarter, loggingPort) {
    val executeCalls = mutableListOf<RecordedExecuteCall>()
    var stopCount = 0
        private set

    override fun execute(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelType: ModelType,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState> {
        executeCalls +=
            RecordedExecuteCall(
                prompt,
                userMessageId,
                assistantMessageId,
                chatId,
                userHasImage,
                modelType,
                null,
                backgroundInferenceEnabled,
            )
        return emptyFlow()
    }

    override fun executeWithOverride(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        userHasImage: Boolean,
        modelOverride: ChatModelOverride,
        resolvedConfiguration: ActiveModelConfiguration,
        backgroundInferenceEnabled: Boolean,
    ): Flow<MessageGenerationState> {
        executeCalls +=
            RecordedExecuteCall(
                prompt,
                userMessageId,
                assistantMessageId,
                chatId,
                userHasImage,
                null,
                modelOverride,
                backgroundInferenceEnabled,
            )
        return emptyFlow()
    }

    override fun stop() {
        stopCount++
    }
}
