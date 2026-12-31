package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.DummySearchIntentClassifier
import com.browntowndev.enclave.application.usecase.chat.DummyToolExecutor
import com.browntowndev.enclave.application.usecase.chat.TurnContextContributors
import com.browntowndev.enclave.application.usecase.chat.TurnContextDependencies
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.fakeActiveModelProvider
import com.browntowndev.enclave.core.testing.fakeMessageRepository
import com.browntowndev.enclave.core.testing.fakeSettingsRepository
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.util.SystemClock

internal fun apiModelConfig(): ActiveModelConfiguration =
    ActiveModelConfiguration(
        id = ApiModelConfigurationId("api-model"),
        isLocal = false,
        name = "API Model",
        modelId = "test-model",
        systemPrompt = "Be concise.",
        reasoningEffort = null,
        temperature = 0.7,
        topK = 40,
        topP = 0.95,
        maxTokens = 512,
        minP = 0.0,
        repetitionPenalty = 1.0,
        contextWindow = 8192,
        thinkingEnabled = false,
        isMultimodal = false,
    )

internal fun localModelConfig(): ActiveModelConfiguration =
    ActiveModelConfiguration(
        id = LocalModelConfigurationId("local-model"),
        isLocal = true,
        name = "Local Model",
        modelId = "local-test-model",
        systemPrompt = "Be concise.",
        reasoningEffort = null,
        temperature = 0.7,
        topK = 40,
        topP = 0.95,
        maxTokens = 512,
        minP = 0.0,
        repetitionPenalty = 1.0,
        contextWindow = 8192,
        thinkingEnabled = false,
        isMultimodal = false,
        localModelFormat = ModelFileFormat.GGUF,
    )

// ENC-943 (LongParameterList): cohesive preparer fixture contract for tests.; grouping rejected: one factory serves every preparer test.
@Suppress("LongParameterList")
internal fun chatInferencePreparer(
    entitlementPort: EntitlementPort,
    monotonicToolActivation: MonotonicToolActivationPort,
    config: ActiveModelConfiguration = apiModelConfig(),
    settings: SettingsData = SettingsData(),
    activeModelProvider: ActiveModelProviderPort? = null,
    defaultModelRepository: FakeDefaultModelPort = FakeDefaultModelPort(),
    searchIntentClassifier: SearchIntentClassifierPort = DummySearchIntentClassifier,
    cacEndpointUrl: String? = "https://daemon.example.com/mcp",
    telemetry: Telemetry = FakeTelemetry(),
    probeResultOverride: com.browntowndev.enclave.domain.model.cac.EndpointProbeResult? = null,
): ChatInferenceRequestPreparer {
    val dependencies =
        TurnContextDependencies(
            memoriesRepository = FakeMemoriesPort(),
            toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
            toolExecutor = DummyToolExecutor,
            searchIntentClassifier = searchIntentClassifier,
            activeModelProvider = activeModelProvider ?: fakeActiveModelProvider(fastConfig = config),
            messageRepository =
                fakeMessageRepository(
                    initialMessages =
                        listOf(
                            Message(
                                id = MessageId("user"),
                                chatId = ChatId("chat-1"),
                                content = Content(text = ""),
                            ),
                        ),
                ),
            defaultModelRepository = defaultModelRepository,
            mediaProviderRepository = FakeMediaProviderPort(),
            mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort(),
            getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase(),
        )
    return ChatInferenceRequestPreparer(
        turnContextDependencies = dependencies,
        settingsRepository = fakeSettingsRepository(settings),
        cacEffectiveEndpointPort =
            FakeCacEffectiveEndpointPort(endpointUrl = cacEndpointUrl).apply {
                this.probeResultOverride = probeResultOverride
            },
        entitlementPort = entitlementPort,
        embeddingEnginePort = FakeEmbeddingEngine(),
        promptComposer = SearchToolPromptComposer(),
        searchIntentClassifier = searchIntentClassifier,
        monotonicToolActivation = monotonicToolActivation,
        turnContextContributors = TurnContextContributors.defaults(dependencies = dependencies),
        clock = SystemClock(),
        telemetry = telemetry,
    )
}
