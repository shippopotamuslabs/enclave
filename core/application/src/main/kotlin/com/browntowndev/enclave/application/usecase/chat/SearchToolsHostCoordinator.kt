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
) {
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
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
        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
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
