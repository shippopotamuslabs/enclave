package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort

/** Default turn-context contributor wiring, applied at composition points. */
object TurnContextContributors {
    fun defaults(
        memoriesRepository: MemoriesPort,
        searchIntentClassifier: SearchIntentClassifierPort,
        toolArgumentsCodecPort: ToolArgumentsCodecPort,
        toolExecutor: ToolExecutorPort,
    ): List<TurnContextContributor> =
        listOf(
            MemoryTurnContextContributor(memoriesRepository = memoriesRepository),
            WebSearchPreRetrievalContributor(
                searchIntentClassifier = searchIntentClassifier,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = toolExecutor,
            ),
            XSearchPreRetrievalContributor(
                searchIntentClassifier = searchIntentClassifier,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                toolExecutor = toolExecutor,
            ),
        )
}
