package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class LoginWithGoogleUseCaseTest {
    private val authManager = FakeAuthManager()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val cryptoManager = FakeCryptoManagerPort()
    private val loggingPort = FakeLoggingPort()
    private val settingsPort = FakeSettingsPort()
    private lateinit var loginWithGoogleUseCase: LoginWithGoogleUseCase

    @BeforeEach
    fun setup() {
        cryptoManager.hasCachedKeyValue = false

        loginWithGoogleUseCase =
            LoginWithGoogleUseCase(authManager, RecordAccountPresenceChoiceUseCase(settingsPort))
    }

    @Test
    fun `google sign-in does not initialize or sync vault while encryption is locked`() =
        runTest {
            val user = UserProfile("uid1", "Name", "email@test.com", null)
            authManager.signInResult = Result.success(user)

            val result = loginWithGoogleUseCase()

            assertTrue(result.isSuccess)
            assertEquals(
                AccountPresenceChoice.SignedIn,
                settingsPort.settingsFlow.first().accountPresenceChoice,
            )
            assertEquals(0, cryptoManager.generateSaltCallCount)
            assertEquals(0, cryptoManager.encodeBase64CallCount)
            assertEquals(0, cloudSyncPort.count("getVaultSalt"))
            assertEquals(0, cloudSyncPort.count("updateVaultSalt"))
            assertEquals(0, cloudSyncPort.count("syncAll"))
            assertEquals(0, cloudSyncPort.count("startListening"))
        }

    @Test
    fun `google sign-in does NOT auto-sync even when vault is unlocked`() =
        runTest {
            val user = UserProfile("uid1", "Name", "email@test.com", null)
            authManager.signInResult = Result.success(user)
            cryptoManager.hasCachedKeyValue = true

            val result = loginWithGoogleUseCase()

            assertTrue(result.isSuccess)
            assertEquals(0, cloudSyncPort.count("syncAll"))
            assertEquals(0, cloudSyncPort.count("enqueueEmbeddingRegeneration"))
            assertEquals(0, cloudSyncPort.count("startListening"))
        }

    @Test
    fun `google sign-in failure does not start listener`() =
        runTest {
            authManager.signInResult = Result.failure(IllegalStateException("network"))

            val result = loginWithGoogleUseCase()

            assertTrue(result.isFailure)
            assertNull(settingsPort.settingsFlow.first().accountPresenceChoice)
            assertEquals(0, cloudSyncPort.count("startListening"))
            assertEquals(0, cloudSyncPort.count("syncAll"))
        }
}
