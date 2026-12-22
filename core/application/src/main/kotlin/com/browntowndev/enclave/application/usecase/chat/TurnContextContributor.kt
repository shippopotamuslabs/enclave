package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.usecase.inference.DeriveXSearchParamsFromPromptUseCase
import com.browntowndev.enclave.application.util.ToolIntentActivationDecision
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.WebSearchParams
import com.browntowndev.enclave.domain.model.inference.XGetThreadParams
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryRetrievalPolicy
import com.browntowndev.enclave.domain.util.ParseOutcome
import com.browntowndev.enclave.domain.util.SearchIntentPolicy
import com.browntowndev.enclave.domain.util.SharedTextPatterns
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.domain.util.suspendRunCatching

/**
 * One turn-context capability (ENC-916 slice 1). The preparer runs
 * the list concurrently, merges in list order, and propagates
 * failures outside each contributor's degraded zone as inline did.
 */
interface TurnContextContributor {
    suspend fun contribute(context: TurnContext): TurnContextContribution
}

/** Immutable per-turn inputs shared by every contributor. */
class TurnContext(
    val prompt: String, val chatId: ChatId, val userMessageId: MessageId, val assistantMessageId: MessageId,
    val modelType: ModelType, val config: ActiveModelConfiguration?, val embedding: FloatArray?,
    val intentDecision: ToolIntentActivationDecision, val xSearchConfigured: Boolean,
)

/** Capability output; fields a contributor does not own stay at defaults. */
data class TurnContextContribution(
    val coreMemories: List<Memory> = emptyList(), val retrievedMemories: List<Memory> = emptyList(),
    val preRetrievalSources: List<WebSearchSource> = emptyList(),
    val retrievedSearchResultJson: String? = null, val retrievedXSearchResultJson: String? = null,
)

class MemoryTurnContextContributor(
    private val memoriesRepository: MemoriesPort,
) : TurnContextContributor {
    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        val coreMemories = memoriesRepository.getCoreMemories()
        val retrievedMemories =
            context.embedding?.let { embedding ->
                memoriesRepository.searchMemories(
                    queryVector = embedding,
                    limit = MemoryRetrievalPolicy.CHAT_RETRIEVAL_LIMIT,
                    maxDistance = MemoryRetrievalPolicy.MAX_L2_DISTANCE,
                    excludeCategories = MemoryRetrievalPolicy.CHAT_EXCLUDED_CATEGORIES,
                )
            } ?: emptyList()
        return TurnContextContribution(coreMemories = coreMemories, retrievedMemories = retrievedMemories)
    }
}

class WebSearchPreRetrievalContributor(
    private val searchIntentClassifier: SearchIntentClassifierPort,
    private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
    private val toolExecutor: ToolExecutorPort,
) : TurnContextContributor {
    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        if (!context.intentDecision.runWebPreRetrieval) return TurnContextContribution()
        // Delegation is observable to the injected classifier; the
        // probability value itself is not consumed here.
        searchIntentClassifier.getSearchIntentProbability(
            requireNotNull(context.embedding) { "Web pre-retrieval requires a prompt embedding" },
        )
        val pair =
            suspendRunCatching {
                val argumentsJson = toolArgumentsCodecPort.encode(WebSearchParams(context.prompt))
                val searchResult =
                    toolExecutor.execute(preRetrievalToolRequest(context, ToolDefinition.WEB_SEARCH.name, argumentsJson))
                webSearchOutcomePair(context.assistantMessageId, searchResult.resultJson)
            }.orDegradedPreRetrieval()
        return TurnContextContribution(preRetrievalSources = pair.first, retrievedSearchResultJson = pair.second)
    }
}

class XSearchPreRetrievalContributor(
    private val searchIntentClassifier: SearchIntentClassifierPort,
    private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
    private val toolExecutor: ToolExecutorPort,
) : TurnContextContributor {
    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        if (!context.xSearchConfigured) return TurnContextContribution()
        val prompt = context.prompt
        val tokens = prompt.split(SharedTextPatterns.WHITESPACE_REGEX)
        val matchedUrl = tokens.firstOrNull { X_STATUS_URL_REGEX.containsMatchIn(it) }?.trimEnd('.', ',', ';', '?', '!')

        val heuristicNonSearch = SearchIntentPolicy.isHeuristicNonSearchPrompt(prompt)
        val researchBypass = SearchIntentPolicy.hasConcurrentResearchIntent(prompt)
        val classifierSaysSearch =
            context.embedding?.let { searchIntentClassifier.requiresSearch(it, SearchIntentPolicy.PRE_RETRIEVAL_THRESHOLD) } == true
        val requiresXSearch = context.xSearchConfigured && classifierSaysSearch && !(heuristicNonSearch && !researchBypass)

        if (matchedUrl != null) {
            val pair =
                suspendRunCatching {
                    val argumentsJson = toolArgumentsCodecPort.encode(XGetThreadParams(matchedUrl))
                    val threadResult =
                        toolExecutor.execute(preRetrievalToolRequest(context, ToolDefinition.X_GET_THREAD.name, argumentsJson))
                    webSearchOutcomePair(context.assistantMessageId, threadResult.resultJson)
                }.orDegradedPreRetrieval()
            return xContribution(pair)
        }
        if (context.intentDecision.activateSearchX || requiresXSearch) {
            val pair =
                suspendRunCatching {
                    val params = DeriveXSearchParamsFromPromptUseCase()(prompt).params
                    if (params != null) {
                        val argumentsJson = toolArgumentsCodecPort.encode(params)
                        val searchResult =
                            toolExecutor.execute(preRetrievalToolRequest(context, ToolDefinition.X_SEARCH.name, argumentsJson))
                        webSearchOutcomePair(context.assistantMessageId, searchResult.resultJson)
                    } else {
                        emptyList<WebSearchSource>() to null
                    }
                }.orDegradedPreRetrieval()
            return xContribution(pair)
        }
        return TurnContextContribution()
    }

    private fun xContribution(pair: Pair<List<WebSearchSource>, String?>) =
        TurnContextContribution(preRetrievalSources = pair.first, retrievedXSearchResultJson = pair.second)

    companion object {
        private val X_STATUS_URL_REGEX =
            Regex(
                """https?://(?:www\.)?(?:x|twitter)\.com/[a-zA-Z0-9_]+/status/(\d+)""",
                RegexOption.IGNORE_CASE,
            )

        fun parseTweetIdFromUrl(tweetUrlOrId: String): String {
            val match = X_STATUS_URL_REGEX.find(tweetUrlOrId)
            if (match != null) {
                return match.groupValues[1]
            }
            // Fallback if it is already just the numeric ID or something else
            val numericOnly = tweetUrlOrId.filter { it.isDigit() }
            return numericOnly.takeIf { it.isNotEmpty() } ?: tweetUrlOrId
        }
    }
}

internal fun preRetrievalToolRequest(context: TurnContext, toolName: String, argumentsJson: String): ToolCallRequest =
    ToolCallRequest(
        toolName = toolName,
        argumentsJson = argumentsJson,
        provider = context.config?.apiProvider?.name ?: "local",
        modelType = context.modelType,
        chatId = context.chatId,
        userMessageId = context.userMessageId,
        assistantMessageId = context.assistantMessageId,
    )

internal fun webSearchOutcomePair(
    messageId: MessageId,
    resultJson: String,
): Pair<List<WebSearchSource>, String?> =
    when (val outcome = WebSearchResultParser.parse(messageId, resultJson)) {
        is ParseOutcome.Parsed -> outcome.value to resultJson
        ParseOutcome.NotThisFormat ->
            emptyList<WebSearchSource>() to resultJson
        is ParseOutcome.Malformed ->
            // Degraded: malformed pre-retrieval payload yields no sources this turn.
            emptyList<WebSearchSource>() to null
    }

internal fun Result<Pair<List<WebSearchSource>, String?>>.orDegradedPreRetrieval(): Pair<List<WebSearchSource>, String?> =
    getOrElse { error ->
        if (error is Error) throw error
        // Degraded: pre-retrieval source unavailable this turn.
        emptyList<WebSearchSource>() to null
    }
