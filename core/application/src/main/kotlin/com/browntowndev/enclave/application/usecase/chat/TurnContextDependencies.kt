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

/**
 * Shared turn-context ports (ENC-916): the dependencies
 * [TurnContextContributors.defaults] wires into the contributors,
 * built once at each composition site and shared with
 * [ChatInferenceRequestPreparer] so both see the same instances.
 */
data class TurnContextDependencies(
    val memoriesRepository: MemoriesPort,
    val searchIntentClassifier: SearchIntentClassifierPort,
    val toolArgumentsCodecPort: ToolArgumentsCodecPort,
    val toolExecutor: ToolExecutorPort,
    val activeModelProvider: ActiveModelProviderPort,
    val messageRepository: MessagePort,
    val defaultModelRepository: DefaultModelPort,
    val mediaProviderRepository: MediaProviderPort,
    val mediaToolDefinitionFactoryPort: MediaToolDefinitionFactoryPort,
    val getProviderCapabilitiesUseCase: GetProviderCapabilitiesUseCase,
)
