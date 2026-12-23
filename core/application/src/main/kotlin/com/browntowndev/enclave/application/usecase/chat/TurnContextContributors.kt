package com.browntowndev.enclave.application.usecase.chat

/** Default turn-context contributor wiring, applied at composition points. */
object TurnContextContributors {
    fun defaults(dependencies: TurnContextDependencies): List<TurnContextContributor> =
        listOf(
            MemoryTurnContextContributor(memoriesRepository = dependencies.memoriesRepository),
            VisionRoutingContributor(
                activeModelProvider = dependencies.activeModelProvider,
                messageRepository = dependencies.messageRepository,
            ),
            MediaToolsContributor(
                defaultModelRepository = dependencies.defaultModelRepository,
                mediaProviderRepository = dependencies.mediaProviderRepository,
                mediaToolDefinitionFactoryPort = dependencies.mediaToolDefinitionFactoryPort,
                getProviderCapabilitiesUseCase = dependencies.getProviderCapabilitiesUseCase,
            ),
            WebSearchPreRetrievalContributor(
                searchIntentClassifier = dependencies.searchIntentClassifier,
                toolArgumentsCodecPort = dependencies.toolArgumentsCodecPort,
                toolExecutor = dependencies.toolExecutor,
            ),
            XSearchPreRetrievalContributor(
                searchIntentClassifier = dependencies.searchIntentClassifier,
                toolArgumentsCodecPort = dependencies.toolArgumentsCodecPort,
                toolExecutor = dependencies.toolExecutor,
            ),
        )
}
