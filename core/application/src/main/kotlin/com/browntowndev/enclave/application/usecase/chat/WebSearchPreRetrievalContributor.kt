package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.WebSearchParams

/** External lane: web pre-retrieval gated on intentDecision.runWebPreRetrieval. */
class WebSearchPreRetrievalContributor(
    private val searchIntentClassifier: SearchIntentClassifierPort,
    private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
    private val toolExecutor: ToolExecutorPort,
) : TurnContextContributor {
    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        if (!context.intentDecision.runWebPreRetrieval) return TurnContextContribution.Empty
        // Delegation is observable to the injected classifier; the
        // probability value itself is not consumed here.
        searchIntentClassifier.getSearchIntentProbability(
            requireNotNull(context.embedding) { "Web pre-retrieval requires a prompt embedding" },
        )
        val pair =
            executePreRetrieval(
                context = context,
                toolName = ToolDefinition.WEB_SEARCH.name,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = toolExecutor,
                params = WebSearchParams(context.prompt),
            )
        return TurnContextContribution.WebSearchContribution(sources = pair.first, resultJson = pair.second)
    }
}
