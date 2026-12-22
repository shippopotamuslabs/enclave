package com.browntowndev.enclave.application.usecase.usecase

import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase

// ---------------------------------------------------------------------------
// FakeSaveApiCredentialsUseCase
// ---------------------------------------------------------------------------

class FakeSaveApiCredentialsUseCase : SaveApiCredentialsUseCase {
    var idToReturn: ApiCredentialsId = ApiCredentialsId("fake-creds")

    override suspend fun invoke(
        credentials: ApiCredentials,
        apiKey: String,
        sourceCredentialAlias: String?,
    ): ApiCredentialsId = idToReturn
}

// ---------------------------------------------------------------------------
// FakeSaveApiModelConfigurationUseCase
// ---------------------------------------------------------------------------

class FakeSaveApiModelConfigurationUseCase : SaveApiModelConfigurationUseCase {
    var idToReturn: Result<ApiModelConfigurationId> =
        Result.success(ApiModelConfigurationId("fake-config"))

    val recordedConfigurations: MutableList<ApiModelConfiguration> = mutableListOf()

    override suspend fun invoke(configuration: ApiModelConfiguration): Result<ApiModelConfigurationId> {
        recordedConfigurations.add(configuration)
        return idToReturn
    }
}
