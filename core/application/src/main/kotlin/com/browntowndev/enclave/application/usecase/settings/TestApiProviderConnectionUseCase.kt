package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelsUseCase
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

open class TestApiProviderConnectionUseCase
    @Inject
    constructor(
        private val fetchApiProviderModelsUseCase: FetchApiProviderModelsUseCase,
    ) {
        open suspend operator fun invoke(
            provider: ApiProvider,
            currentApiKey: String,
            credentialAlias: String?,
            baseUrl: String?,
        ): Result<Unit> =
            suspendRunCatching {
                fetchApiProviderModelsUseCase(
                    provider = provider,
                    currentApiKey = currentApiKey,
                    credentialAlias = credentialAlias,
                    baseUrl = baseUrl,
                )
            }.map { }
    }
