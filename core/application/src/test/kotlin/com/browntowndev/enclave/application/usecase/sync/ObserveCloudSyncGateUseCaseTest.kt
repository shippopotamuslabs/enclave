package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * BUG-04 — Application-level cloud sync gate stops listeners when unsafe; start is owned by
 * [StartCloudSyncListeningUseCase][com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase].
 * Only [EntitlementState.NotEntitled] stops sync; [EntitlementState.Checking] and [EntitlementState.Error] keep the existing
 * retryable-error behavior and [EntitlementState.SignedOut] keeps the existing sign-in gate.
 * Moved from :app with the gate itself in ENC-786.
 */
class ObserveCloudSyncGateUseCaseTest {
    private val cloudSyncPort = FakeCloudSyncPort()
    private val useCase =
        ObserveCloudSyncGateUseCase(
            authManager = FakeAuthManager(),
            cryptoManager = FakeCryptoManagerPort(),
            observeEntitlementStateUseCase = ObserveEntitlementStateUseCase(FakeEntitlementPort()),
            cloudSyncPort = cloudSyncPort,
        )
    private val authenticated = AuthState.Authenticated(UserProfile("uid", "User", "u@example.com", null))

    @Test
    fun `authenticated and vault unlocked does not start or stop listening`() {
        useCase.onAuthAndVaultStateChanged(
            authenticated,
            isVaultUnlocked = true,
            EntitlementState.Entitled(),
        )

        assertEquals(0, cloudSyncPort.count("stopListening"))
        assertEquals(0, cloudSyncPort.count("startListening"))
    }

    @Test
    fun `authenticated but vault locked stops listening without starting`() {
        useCase.onAuthAndVaultStateChanged(
            authenticated,
            isVaultUnlocked = false,
            EntitlementState.Entitled(),
        )

        assertEquals(1, cloudSyncPort.count("stopListening"))
        assertEquals(0, cloudSyncPort.count("startListening"))
    }

    @Test
    fun `unauthenticated stops listening`() {
        useCase.onAuthAndVaultStateChanged(
            AuthState.Unauthenticated,
            isVaultUnlocked = true,
            EntitlementState.SignedOut,
        )

        assertEquals(1, cloudSyncPort.count("stopListening"))
        assertEquals(0, cloudSyncPort.count("startListening"))
    }

    @Test
    fun `auth loading does not start listening`() {
        useCase.onAuthAndVaultStateChanged(
            AuthState.Loading,
            isVaultUnlocked = true,
            EntitlementState.Checking,
        )

        assertEquals(0, cloudSyncPort.count("startListening"))
    }

    @Test
    fun `lapse mid-session stops listening without starting`() {
        useCase.onAuthAndVaultStateChanged(
            authenticated,
            isVaultUnlocked = true,
            EntitlementState.NotEntitled,
        )

        assertEquals(1, cloudSyncPort.count("stopListening"))
        assertEquals(0, cloudSyncPort.count("startListening"))
    }

    @Test
    fun `unknown entitlement keeps existing behavior`() {
        useCase.onAuthAndVaultStateChanged(
            authenticated,
            isVaultUnlocked = true,
            EntitlementState.Checking,
        )

        assertEquals(0, cloudSyncPort.count("stopListening"))
        assertEquals(0, cloudSyncPort.count("startListening"))
    }

    @Test
    fun `signed out entitlement keeps existing unauthenticated behavior`() {
        useCase.onAuthAndVaultStateChanged(
            AuthState.Unauthenticated,
            isVaultUnlocked = true,
            EntitlementState.SignedOut,
        )

        assertEquals(1, cloudSyncPort.count("stopListening"))
        assertEquals(0, cloudSyncPort.count("startListening"))
    }
}
