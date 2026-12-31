package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.application.port.cac.NoopCacEffectiveEndpointPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.PromptComposerPort
import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.repository.AllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.util.ToolIntentActivationDecision
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.util.Clock

// ENC-943 (LongParameterList, 12 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
class ChatInferenceRequestPreparer(
    private val turnContextDependencies: TurnContextDependencies,
    private val settingsRepository: SettingsPort,
    private val entitlementPort: EntitlementPort,
    private val cacEffectiveEndpointPort: CacEffectiveEndpointPort =
        NoopCacEffectiveEndpointPort,
    private val embeddingEnginePort: EmbeddingEnginePort,
    private val promptComposer: PromptComposerPort,
    private val searchIntentClassifier: SearchIntentClassifierPort = DummySearchIntentClassifier,
    private val monotonicToolActivation: MonotonicToolActivationPort,
    private val toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
    private val allowedExtractUrlStore: AllowedExtractUrlStorePort = DenyAllowedExtractUrlStorePort,
    private val clock: Clock,
    private val turnContextContributors: List<TurnContextContributor>,
    private val telemetry: Telemetry = NoopTelemetry,
) {

    private val searchResolver =
        ChatInferenceSearchResolver(
            turnContextDependencies = turnContextDependencies,
            settingsRepository = settingsRepository,
            entitlementPort = entitlementPort,
            cacEffectiveEndpointPort = cacEffectiveEndpointPort,
            allowedExtractUrlStore = allowedExtractUrlStore,
            searchIntentClassifier = searchIntentClassifier,
            embeddingEnginePort = embeddingEnginePort,
            turnContextContributors = turnContextContributors,
            clock = clock,
            telemetry = telemetry,
        )
    private val toolPlanBuilder =
        ChatInferenceToolPlanBuilder(
            monotonicToolActivation = monotonicToolActivation,
            promptComposer = promptComposer,
            clock = clock,
            embeddingEnginePort = embeddingEnginePort,
            toolSearchEmbeddingCache = toolSearchEmbeddingCache,
            telemetry = telemetry,
        )

    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend operator fun invoke(
        prompt: String,
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        modelType: ModelType,
        explicitConfiguration: ActiveModelConfiguration? = null,
        historyMessages: List<Message>? = null,
    ): PreparedChatInferenceRequest {
        val searchConfig =
            searchResolver.resolveSearchConfiguration(
                prompt = prompt,
                chatId = chatId,
                userMessageId = userMessageId,
                modelType = modelType,
                explicitConfiguration = explicitConfiguration,
                historyMessages = historyMessages,
            )
        val turnResolution =
            searchResolver.resolveTurnContributions(
                prompt = prompt,
                chatId = chatId,
                userMessageId = userMessageId,
                assistantMessageId = assistantMessageId,
                modelType = modelType,
                historyMessages = historyMessages,
                searchConfig = searchConfig,
            )
        val toolPlan =
            toolPlanBuilder.resolveToolActivationPlan(
                chatId = chatId,
                searchConfig = searchConfig,
                turnResolution = turnResolution,
            )
        return toolPlanBuilder.buildPreparedChatRequest(
            prompt = prompt,
            chatId = chatId,
            userMessageId = userMessageId,
            assistantMessageId = assistantMessageId,
            modelType = modelType,
            searchConfig = searchConfig,
            turnResolution = turnResolution,
            toolPlan = toolPlan,
        )
    }

}

internal fun resolveLocalReasoningBudget(config: ActiveModelConfiguration?): Int {
    if (
        config?.isLocal != true ||
        config.localModelFormat != ModelFileFormat.GGUF ||
        !config.thinkingEnabled
    ) {
        return 0
    }
    return config.reasoningBudget
        ?: LocalModelConfiguration.defaultReasoningBudget(config.contextWindow ?: 4096)
}

data class PreparedChatInferenceRequest(
    val prompt: String,
    val options: GenerationOptions,
    val preRetrievalSources: List<WebSearchSource> = emptyList(),
    val preRetrievalXResultJson: String? = null,
)

internal data class ComposedInferencePrompts(
    val systemPrompt: String?,
    val volatileTurnContext: String?,
)

internal enum class ChatImageHandling {
    NONE,
    DIRECT,
    TOOL,
}

internal fun prepareChatPrompt(
    prompt: String,
    hasImageContext: Boolean,
    imageHandling: ChatImageHandling,
    fileAttachments: List<com.browntowndev.enclave.domain.model.chat.FileAttachment> = emptyList(),
): String {
    val filePrefix =
        if (fileAttachments.isNotEmpty()) {
            fileAttachments.joinToString(separator = "\n\n") { file ->
                """
                File attached: ${file.name}
                Content:
                ${file.content}
                """.trimIndent()
            }
        } else {
            null
        }

    val imagePrefix =
        if (hasImageContext && imageHandling != ChatImageHandling.NONE) {
            when (imageHandling) {
                ChatImageHandling.DIRECT -> "The user attached one or more images."
                ChatImageHandling.TOOL -> "The user attached one or more images. If you need to inspect them, use attached_image_inspect."
                ChatImageHandling.NONE -> "The user attached one or more images."
            }
        } else {
            null
        }

    val contextHeader =
        listOfNotNull(filePrefix, imagePrefix)
            .joinToString(separator = "\n\n")

    if (contextHeader.isBlank()) return prompt

    return if (prompt.isBlank()) {
        """
        $contextHeader

        Respond helpfully based on the context.
        """.trimIndent()
    } else {
        """
        $contextHeader

        User request:
        ${prompt.trim()}
        """.trimIndent()
    }
}

object DummySearchIntentClassifier : SearchIntentClassifierPort {
    override fun requiresSearch(
        embedding: FloatArray,
        threshold: Float,
    ): Boolean = false

    override fun getSearchIntentProbability(embedding: FloatArray): Float = 0.0f
}

object DummyToolExecutor : ToolExecutorPort {
    override suspend fun execute(request: ToolCallRequest): ToolExecutionResult = ToolExecutionResult(request.toolName, "{}")
}

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class SearchConfiguration(
    val settings: SettingsData,
    val config: ActiveModelConfiguration?,
    val webSearchConfigured: Boolean,
    val xSearchConfigured: Boolean,
    val cacAccess: CacAccess,
    val cacReachable: Boolean,
    // ENC-1356: true only on a confirmed-down probe verdict (consecutive
    // failures, no recent success). The tool plan builder fails the turn
    // loudly on this verdict instead of silently routing to docgen.
    val cacConfirmedDown: Boolean = false,
    // ENC-1356: false only when no endpoint URL resolved at all
    // (NO_ENDPOINT). There is nothing to fail open to on that verdict.
    val cacEndpointResolved: Boolean = true,
    val userMessage: Message?,
    val reasoningBudget: Int,
    // ENC-1342: true only when cacAccess/cacReachable were computed from a
    // settled (non-Checking) entitlement state. Required (no default) so
    // every construction states it explicitly. The tool plan builder may pin
    // a document route only when this holds.
    val entitlementSettled: Boolean,
    // ENC-1354 decision-trace correlation for the turn verdict; default
    // keeps non-resolver constructions (tests) compiling.
    val correlationId: CorrelationId? = null,
)

internal class ToolActivationPlan(
    val strategy: ToolCallStrategy,
    val toolingEnabled: Boolean,
    val toolCatalog: List<ToolCatalogEntry>,
    val activeTools: List<ToolDefinition>,
    val toolSearchIndex: ToolSearchIndexSnapshot?,
)

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class TurnResolution(
    val intentDecision: ToolIntentActivationDecision,
    val resolved: ResolvedContributions,
    val resolvedImageTarget: ResolvedImageTarget?,
    val hasImageContext: Boolean,
    val imageHandling: ChatImageHandling,
    val imageTool: ToolDefinition?,
    val videoTool: ToolDefinition?,
    val musicTool: ToolDefinition?,
)

/** Contributions folded into the fields the request assembly consumes. */
internal data class ResolvedContributions(
    val coreMemories: List<Memory>,
    val retrievedMemories: List<Memory>,
    val retrievedSearchResults: String?,
    val retrievedXSearchResults: String?,
    val preRetrievalSources: List<WebSearchSource>,
    val visionContribution: VisionContribution?,
    val mediaContribution: TurnContextContribution.MediaContribution?,
)
