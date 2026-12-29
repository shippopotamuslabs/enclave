package com.browntowndev.enclave.application.usecase.onboarding

import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialOutcome
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft
import com.browntowndev.enclave.application.usecase.settings.ApiPresetRoutingPolicy
import com.browntowndev.enclave.application.usecase.settings.toApiModelConfiguration
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import javax.inject.Inject

class BulkAssignApiProviderUseCaseImpl
    @Inject
    constructor(
        private val saveByokCredentialUseCase: SaveByokCredentialUseCase,
        private val saveApiModelConfigurationUseCase: SaveApiModelConfigurationUseCase,
        private val setDefaultModelUseCase: SetDefaultModelUseCase,
        private val observeAccountPresenceUseCase: ObserveAccountPresenceUseCase,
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
                // ENC-1345: the shared BYOK save owns the enroll/local
                // gate; signed in exactly when presence is SignedIn.
                val isSignedIn =
                    observeAccountPresenceUseCase().first() == AccountPresence.SignedIn
                val outcome =
                    saveByokCredentialUseCase(
                        credentials = credentials,
                        apiKey = apiKey,
                        isSignedIn = isSignedIn,
                    )
                val credentialsId =
                    when (outcome) {
                        is SaveByokCredentialOutcome.Enrolled -> outcome.localCredentialsId
                        is SaveByokCredentialOutcome.SavedLocally -> outcome.localCredentialsId
                        is SaveByokCredentialOutcome.Blocked ->
                            return@suspendRunCatching Result.failure<ApiCredentialsId>(
                                InferenceModelNotConfiguredException(outcome.reason.message),
                            )
                    }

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
