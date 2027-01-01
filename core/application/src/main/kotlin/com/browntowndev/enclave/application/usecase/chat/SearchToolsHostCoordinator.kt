package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.SearchToolsCallArgs
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.browntowndev.enclave.domain.model.inference.ToolSearchResult
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.NoopToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock

data class SearchToolsHostInput(
    val query: String,
    val limit: Int,
    val toolCatalog: List<ToolCatalogEntry>,
    val activationRegistry: ToolSessionActivationRegistry,
    val providedIndex: ToolSearchIndexSnapshot?,
    val strategy: ToolCallStrategy,
    val chatId: ChatId?,
)

/**
 * Shared discovery-tool host path for API (RustLoop) and LiteRT.
 * Parses args, resolves hybrid search, updates [ToolSessionActivationRegistry].
 */
class SearchToolsHostCoordinator(
    private val embeddingEngine: EmbeddingEnginePort,
    private val toolSearchResolver: ToolSearchResolverPort,
    private val embeddingCache: ToolSearchEmbeddingCachePort = NoopToolSearchEmbeddingCachePort,
    private val telemetry: Telemetry = NoopTelemetry,
    private val clock: Clock = SystemClock(),
) {
    // ENC-1432 (LongParameterList): host tool surface: the host passes arguments and catalog by name
    @Suppress("LongParameterList")
    suspend fun executeFromArguments(
        argumentsJson: String,
        toolCatalog: List<ToolCatalogEntry>,
        activationRegistry: ToolSessionActivationRegistry,
        providedIndex: ToolSearchIndexSnapshot?,
        strategy: ToolCallStrategy,
        chatId: ChatId?,
    ): ToolSearchResult = execute(inputFrom(argumentsJson, toolCatalog, activationRegistry, providedIndex, strategy, chatId))

    suspend fun execute(input: SearchToolsHostInput): ToolSearchResult {
        val effectiveLimit = input.limit.coerceIn(1, ToolSearchThresholds.MAX_SEARCH_LIMIT)
        val searchIndex =
            input.providedIndex
                ?: ToolSearchCatalogBuilder.build(
                    catalog = input.toolCatalog,
                    embeddingEngine = embeddingEngine,
                    embeddingCache = embeddingCache,
                    telemetry = telemetry,
                    clock = clock,
                )
        val activeTools =
            input.activationRegistry
                .orderedActiveNames()
                .mapNotNull(ToolDefinition::fromName)
        val resolution =
            toolSearchResolver.resolve(
                query = input.query,
                limit = effectiveLimit,
                toolCatalog = input.toolCatalog,
                activeTools = activeTools,
                searchIndex = searchIndex,
                embeddingEngine = embeddingEngine,
                strategy = input.strategy,
            )
        // ENC-1318: ToolSearchResolverCore expands atomic families and transitive
        // prerequisites before rendering the payload. Re-applying the idempotent
        // expansion here guarantees that even scripted/fake resolvers return the
        // exact same list to the registry, the caller, and Rust agent_core.
        val expandedActivated =
            ToolDefinition.expandFamiliesAndPrerequisites(resolution.activatedToolNames)
        input.activationRegistry.applySearchActivations(
            activatedNames = expandedActivated,
            chatId = input.chatId,
        )
        return resolution.copy(activatedToolNames = expandedActivated)
    }

    companion object {
        // ENC-1432 (LongParameterList): single-operation contract: parameters are the distinct resolved inputs the caller passes by name
        @Suppress("LongParameterList")
        fun inputFrom(
            argumentsJson: String,
            toolCatalog: List<ToolCatalogEntry>,
            activationRegistry: ToolSessionActivationRegistry,
            providedIndex: ToolSearchIndexSnapshot?,
            strategy: ToolCallStrategy,
            chatId: ChatId?,
        ): SearchToolsHostInput {
            val args = SearchToolsCallArgs.parse(argumentsJson)
            return SearchToolsHostInput(
                query = args.query,
                limit = args.limit,
                toolCatalog = toolCatalog,
                activationRegistry = activationRegistry,
                providedIndex = providedIndex,
                strategy = strategy,
                chatId = chatId,
            )
        }
    }
}
