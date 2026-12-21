package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.settings.ApiPresetRoutingPolicy
import com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

class BulkAssignApiProviderUseCaseImpl
    @Inject
    constructor(
        private val saveApiCredentialsUseCase: SaveApiCredentialsUseCase,
        private val saveApiModelConfigurationUseCase: SaveApiModelConfigurationUseCase,
        private val setDefaultModelUseCase: SetDefaultModelUseCase,
    ) : BulkAssignApiProviderUseCase {
        override suspend fun invoke(
            credentials: ApiCredentials,
            apiKey: String,
            presetDraft: ApiPresetDraft,
            targetSlots: List<ModelType>,
        ): Result<ApiCredentialsId> {
            if (!credentials.provider.supportsChat) {
                return Result.failure(
                    IllegalArgumentException(
                        "${credentials.provider.displayName} is media-only and cannot be assigned to chat model slots.",
                    ),
                )
            }
            return suspendRunCatching {
                val credentialsId = saveApiCredentialsUseCase(credentials, apiKey)

                val persistedConfiguration =
                    presetDraft
                        .copy(id = ApiModelConfigurationId(""))
                        .toApiModelConfiguration(
                            apiCredentialsId = credentialsId,
                            provider = credentials.provider,
                            routingPolicy = ApiPresetRoutingPolicy.GATE_AND_PIN,
                        )
                val configId = saveApiModelConfigurationUseCase(persistedConfiguration).getOrThrow()

                val assignmentFailure =
                    targetSlots.firstNotNullOfOrNull { slot ->
                        setDefaultModelUseCase(
                            modelType = slot,
                            target = DefaultModelTarget.Api(configId),
                        ).failureOrNull()
                    }
                if (assignmentFailure != null) {
                    Result.failure(assignmentFailure)
                } else {
                    Result.success(credentialsId)
                }
            }.fold(
                onSuccess = { it },
                onFailure = { Result.failure(it) },
            )
        }
    }
