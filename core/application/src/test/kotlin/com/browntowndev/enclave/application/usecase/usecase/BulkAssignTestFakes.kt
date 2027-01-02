package com.browntowndev.enclave.application.usecase.usecase

import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialOutcome
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

// ---------------------------------------------------------------------------
// FakeSaveApiCredentialsUseCase
// ---------------------------------------------------------------------------

class FakeSaveApiCredentialsUseCase : SaveApiCredentialsUseCase {
    var idToReturn: ApiCredentialsId = ApiCredentialsId("fake-creds")

    data class Args(
        val credentials: ApiCredentials,
        val apiKey: String,
        val sourceCredentialAlias: String?,
    )

    val calls = mutableListOf<Args>()

    override suspend fun invoke(
        credentials: ApiCredentials,
        apiKey: String,
        sourceCredentialAlias: String?,
    ): ApiCredentialsId {
        calls += Args(credentials, apiKey, sourceCredentialAlias)
        return idToReturn
    }
}

// ---------------------------------------------------------------------------
// FakeSaveByokCredentialUseCase
// ---------------------------------------------------------------------------

class FakeSaveByokCredentialUseCase : SaveByokCredentialUseCase {
    var result: SaveByokCredentialOutcome =
        SaveByokCredentialOutcome.SavedLocally(ApiCredentialsId("fake-creds"))
    var failure: Throwable? = null

    data class Args(
        val credentials: ApiCredentials,
        val apiKey: String,
        val isSignedIn: Boolean,
        val hasReusableSelection: Boolean = false,
    )

    val calls = mutableListOf<Args>()

    override suspend fun invoke(
        credentials: ApiCredentials,
        apiKey: String,
        isSignedIn: Boolean,
        hasReusableSelection: Boolean,
    ): SaveByokCredentialOutcome {
        calls += Args(credentials, apiKey, isSignedIn, hasReusableSelection)
        failure?.let { throw it }
        return result
    }
}

// ---------------------------------------------------------------------------
// FakeObserveAccountPresenceUseCase
// ---------------------------------------------------------------------------

class FakeObserveAccountPresenceUseCase(
    var presence: AccountPresence = AccountPresence.SignedIn,
) : ObserveAccountPresenceUseCase(FakeAuthManager(), FakeSettingsPort()) {
    override fun invoke(): Flow<AccountPresence> = flowOf(presence)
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
