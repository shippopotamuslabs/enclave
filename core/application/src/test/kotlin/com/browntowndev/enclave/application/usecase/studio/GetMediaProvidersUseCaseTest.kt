package com.browntowndev.enclave.application.usecase.studio

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class GetMediaProvidersUseCaseTest {
    private val asset =
        MediaProviderAsset(
            id = MediaProviderId("media-1"),
            displayName = "Images",
            provider = ApiProvider.OPENAI,
            capability = MediaCapability.IMAGE,
            credentialAlias = "alias-1",
        )

    private fun useCase(
        authState: AuthState,
        choice: AccountPresenceChoice? = null,
    ): GetMediaProvidersUseCase =
        GetMediaProvidersUseCase(
            FakeMediaProviderPort(initial = listOf(asset)),
            ObserveAccountPresenceUseCase(
                FakeAuthManager(authState),
                FakeSettingsPort(SettingsData(accountPresenceChoice = choice)),
            ),
        )

    @Test
    fun `unauthenticated emits no media providers`() =
        runTest {
            val result = useCase(AuthState.Unauthenticated).invoke().first()

            assertEquals(emptyList<MediaProviderAsset>(), result)
        }

    @Test
    fun `loading with no-account choice emits no media providers`() =
        runTest {
            val result =
                useCase(AuthState.Loading, AccountPresenceChoice.NoAccount).invoke().first()

            assertEquals(emptyList<MediaProviderAsset>(), result)
        }

    @Test
    fun `authenticated passes media providers through`() =
        runTest {
            val authState = AuthState.Authenticated(UserProfile("uid", "User", "u@example.com", null))
            val result = useCase(authState).invoke().first()

            assertEquals(listOf(asset), result)
        }
}
