package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.usecase.inference.DeriveXSearchParamsFromPromptUseCase
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.XGetThreadParams
import com.browntowndev.enclave.domain.util.SearchIntentPolicy
import com.browntowndev.enclave.domain.util.SharedTextPatterns

/** External lane: X pre-retrieval gated on xSearchConfigured and search intent. */
class XSearchPreRetrievalContributor(
    private val searchIntentClassifier: SearchIntentClassifierPort,
    private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
    private val toolExecutor: ToolExecutorPort,
) : TurnContextContributor {
    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        if (!context.xSearchConfigured) return TurnContextContribution.Empty
        val prompt = context.prompt
        val tokens = prompt.split(SharedTextPatterns.WHITESPACE_REGEX)
        val matchedUrl =
            tokens.firstOrNull { XStatusUrlParser.X_STATUS_URL_REGEX.containsMatchIn(it) }
                ?.trimEnd('.', ',', ';', '?', '!')

        val heuristicNonSearch = SearchIntentPolicy.isHeuristicNonSearchPrompt(prompt)
        val researchBypass = SearchIntentPolicy.hasConcurrentResearchIntent(prompt)
        val classifierSaysSearch =
            context.embedding?.let { searchIntentClassifier.requiresSearch(it, SearchIntentPolicy.PRE_RETRIEVAL_THRESHOLD) } == true
        val requiresXSearch = context.xSearchConfigured && classifierSaysSearch && !(heuristicNonSearch && !researchBypass)

        if (matchedUrl != null) {
            val pair =
                executePreRetrieval(
                    context = context,
                    toolName = ToolDefinition.X_GET_THREAD.name,
                    toolArgumentsCodecPort = toolArgumentsCodecPort,
                    toolExecutor = toolExecutor,
                    params = XGetThreadParams(matchedUrl),
                )
            return xContribution(pair)
        }
        if (context.intentDecision.activateSearchX || requiresXSearch) {
            val params = DeriveXSearchParamsFromPromptUseCase()(prompt).params
            if (params == null) {
                return xContribution(pair = emptyList<WebSearchSource>() to null)
            }
            val pair =
                executePreRetrieval(
                    context = context,
                    toolName = ToolDefinition.X_SEARCH.name,
                    toolArgumentsCodecPort = toolArgumentsCodecPort,
                    toolExecutor = toolExecutor,
                    params = params,
                )
            return xContribution(pair)
        }
        return TurnContextContribution.Empty
    }

    private fun xContribution(pair: Pair<List<WebSearchSource>, String?>): TurnContextContribution =
        TurnContextContribution.XSearchContribution(sources = pair.first, resultJson = pair.second)
}
