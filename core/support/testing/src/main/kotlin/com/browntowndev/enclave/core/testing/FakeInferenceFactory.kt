package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import kotlinx.coroutines.CompletableDeferred

/**
 * [InferenceFactoryPort] fake (ENC-28). Records which model types / config ids
 * were invoked and runs the caller's block against [llm]. When [blockGate] is
 * set, invocations suspend on it first (concurrency tests use it to hold a
 * pipeline step open).
 */
class FakeInferenceFactory(
    val llm: FakeLlmInferencePort = FakeLlmInferencePort(),
) : InferenceFactoryPort {
    val invokedModelTypes = mutableListOf<ModelType>()
    val invokedLocalConfigIds = mutableListOf<LocalModelConfigurationId>()
    val invokedApiConfigIds = mutableListOf<ApiModelConfigurationId>()
    val invokedProvidedConfigIds = mutableListOf<ProvidedModelConfigurationId>()

    var blockGate: CompletableDeferred<Unit>? = null

    /** When set, every with* call throws this instead of running the block (ENC-28). */
    var invocationFailure: Throwable? = null

    /** Invoked at the top of every with* call (ENC-28). */
    var onEntered: (() -> Unit)? = null

    private fun enter() {
        onEntered?.invoke()
        invocationFailure?.let { throw it }
    }

    override suspend fun <T> withInferenceService(
        modelType: ModelType,
        block: suspend (LlmInferencePort) -> T,
    ): T {
        invokedModelTypes += modelType
        enter()
        blockGate?.await()
        return block(llm)
    }

    override suspend fun <T> withInferenceServiceForLocalConfig(
        configId: LocalModelConfigurationId,
        block: suspend (LlmInferencePort) -> T,
    ): T {
        invokedLocalConfigIds += configId
        enter()
        blockGate?.await()
        return block(llm)
    }

    override suspend fun <T> withRawApiServiceForConfig(
        configId: ApiModelConfigurationId,
        block: suspend (LlmInferencePort) -> T,
    ): T {
        invokedApiConfigIds += configId
        enter()
        blockGate?.await()
        return block(llm)
    }

    override suspend fun <T> withApiServiceForConfig(
        configId: ApiModelConfigurationId,
        block: suspend (LlmInferencePort) -> T,
    ): T {
        invokedApiConfigIds += configId
        enter()
        blockGate?.await()
        return block(llm)
    }

    override suspend fun <T> withProvidedServiceForModel(
        configId: ProvidedModelConfigurationId,
        block: suspend (LlmInferencePort) -> T,
    ): T {
        invokedProvidedConfigIds += configId
        enter()
        blockGate?.await()
        return block(llm)
    }
}
