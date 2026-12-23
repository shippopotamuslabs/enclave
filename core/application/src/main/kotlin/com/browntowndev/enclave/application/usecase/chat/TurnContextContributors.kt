package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.SearchIntentClassifierPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.media.MediaToolDefinitionFactoryPort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase

/** Default turn-context contributor wiring, applied at composition points. */
object TurnContextContributors {
    fun defaults(
        memoriesRepository: MemoriesPort,
        searchIntentClassifier: SearchIntentClassifierPort,
        toolArgumentsCodecPort: ToolArgumentsCodecPort,
        toolExecutor: ToolExecutorPort,
        activeModelProvider: ActiveModelProviderPort,
        messageRepository: MessagePort,
        defaultModelRepository: DefaultModelPort,
        mediaProviderRepository: MediaProviderPort,
        mediaToolDefinitionFactoryPort: MediaToolDefinitionFactoryPort,
        getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
    ): List<TurnContextContributor> =
        listOf(
            MemoryTurnContextContributor(memoriesRepository = memoriesRepository),
            VisionRoutingContributor(
                activeModelProvider = activeModelProvider,
                messageRepository = messageRepository,
            ),
            MediaToolsContributor(
                defaultModelRepository = defaultModelRepository,
                mediaProviderRepository = mediaProviderRepository,
                mediaToolDefinitionFactoryPort = mediaToolDefinitionFactoryPort,
                getProviderCapabilitiesUseCase = getProviderCapabilitiesUseCase,
            ),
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
