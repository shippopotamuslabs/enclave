package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import javax.inject.Inject

/**
 * Typed outcome of resolving a model's display name (ENC-275). [DecryptFailed]
 * means the stored configuration exists but could not be decrypted; presentation
 * renders its own vault-unlock copy for that branch instead of a name.
 */
sealed interface ModelDisplayNameResult {
    data class Resolved(
        val name: String,
        /**
         * Routing source of the resolved configuration (ENC-593), read from
         * the same configuration as [name] so the chat header badge can
         * never disagree with the shown model. Null when no configuration
         * is registered; presentation then shows no badge.
         */
        val source: ModelSource? = null,
    ) : ModelDisplayNameResult

    data object DecryptFailed : ModelDisplayNameResult
}

/**
 * Use case for getting the display name of a model.
 */
open class GetModelDisplayNameUseCase
    @Inject
    constructor(
        private val activeModelProvider: ActiveModelProviderPort,
    ) {
        /**
         * Returns the display name of the model for the given type.
         *
         * @param modelType The type of model to get display name for
         * @return [ModelDisplayNameResult.Resolved] with the display name (empty
         * string when no model is registered), or
         * [ModelDisplayNameResult.DecryptFailed] when the stored configuration
         * cannot be decrypted.
         */
        open suspend operator fun invoke(modelType: ModelType): ModelDisplayNameResult =
            try {
                val configuration = activeModelProvider.getActiveConfiguration(modelType)
                ModelDisplayNameResult.Resolved(
                    name = configuration?.name ?: "",
                    source = configuration?.source(),
                )
            } catch (_: ActiveModelConfigurationDecryptException) {
                ModelDisplayNameResult.DecryptFailed
            }
    }

/** Routing source of one active configuration: Provided wins (ENC-1148). */
private fun ActiveModelConfiguration.source(): ModelSource =
    when {
        isProvided -> ModelSource.PROVIDED
        isLocal -> ModelSource.ON_DEVICE
        else -> ModelSource.API
    }
