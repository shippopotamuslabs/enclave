package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.InferenceType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "InferenceFactory"

internal class InferenceFactoryLocalRunner(
    private val defaultModelRepository: DefaultModelPort,
    private val inferenceLockManager: InferenceLockManager,
    private val loggingPort: LoggingPort,
    private val providedServiceResolver: ProvidedInferenceServiceResolver,
    private val localServiceResolver: LocalInferenceServiceResolver,
) {
    internal suspend fun <T> withInferenceServiceImpl(
        modelType: ModelType,
        block: suspend (LlmInferencePort) -> T,
    ): T {
        val defaultAssignment =
            withContext(Dispatchers.IO) {
                defaultModelRepository.getDefault(modelType)
            }
        val lockType = resolveLockType(modelType, defaultAssignment)

        if (!inferenceLockManager.acquireLock(lockType)) {
            throw InferenceBusyException()
        }

        loggingPort.info(TAG, "AgentLoop: [agent_core] modelType=$modelType")

        val service =
            try {
                withContext(Dispatchers.IO) {
                    if (defaultAssignment?.source == ModelSource.PROVIDED) {
                        providedServiceResolver.resolveOrCreateProvidedService(modelType, defaultAssignment)
                    } else {
                        localServiceResolver.resolveService(modelType, defaultAssignment)
                    }
                }
            } catch (e: CancellationException) {
                inferenceLockManager.releaseLock(lockType)
                throw e
            } catch (e: Exception) {
                inferenceLockManager.releaseLock(lockType)
                throw e
            }

        return try {
            block(service)
        } finally {
            inferenceLockManager.releaseLock(lockType)
        }
    }

    internal suspend fun <T> withInferenceServiceForLocalConfigImpl(
        configId: com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId,
        block: suspend (LlmInferencePort) -> T,
    ): T {
        // Override presets use the on-device lock since they load local weights.
        val lockType = InferenceType.ON_DEVICE

        if (!inferenceLockManager.acquireLock(lockType)) {
            throw InferenceBusyException()
        }

        loggingPort.info(TAG, "AgentLoop: [agent_core] localOverrideConfigId=$configId")

        val service =
            try {
                withContext(Dispatchers.IO) {
                    localServiceResolver.resolveLocalServiceForConfigId(configId)
                }
            } catch (e: CancellationException) {
                inferenceLockManager.releaseLock(lockType)
                throw e
            } catch (e: Exception) {
                inferenceLockManager.releaseLock(lockType)
                throw e
            }

        return try {
            block(service)
        } finally {
            inferenceLockManager.releaseLock(lockType)
        }
    }
}

internal fun resolveLockType(
    modelType: ModelType,
    defaultAssignment: DefaultModelAssignment?,
): InferenceType =
    when {
        modelType == ModelType.VISION -> InferenceType.BYOK
        // Provided is network inference through the proxy, under the
        // same lock family as BYOK (never the on-device engine lock).
        defaultAssignment?.source == ModelSource.PROVIDED -> InferenceType.BYOK
        defaultAssignment?.apiConfigId != null -> InferenceType.BYOK
        else -> InferenceType.ON_DEVICE
    }
