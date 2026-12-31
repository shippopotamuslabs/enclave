package com.browntowndev.enclave.sync

import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase
import com.browntowndev.enclave.application.usecase.sync.ObserveCloudSyncGateUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * BUG-04 — listener start is owned by the use case; Application must not race it on unlock.
 * Drives a REAL [StartCloudSyncListeningUseCase] against a fake [FakeCloudSyncPort] so the test
 * fails if the use case does not invoke `syncRemoteChangesFromCloud()` strictly before
 * `startListening()`.
 */
class CloudSyncStartOrderingTest {
    private val cloudSyncPort = FakeCloudSyncPort()
    private val authenticated = AuthState.Authenticated(UserProfile("uid", "User", "u@example.com", null))

    @Test
    fun `vault unlock starts listener only through use case not application gate`() =
        runTest {
            val realUseCase =
                StartCloudSyncListeningUseCase(
                    cloudSyncPort,
                    FakeEntitlementPort(EntitlementState.Entitled()),
                )

            // ENC-786: onAuthAndVaultStateChanged is internal to
            // :core:application, so drive the gate through start(scope)
            // with fakes seeded to authenticated + unlocked + entitled.
            val cryptoManager = FakeCryptoManagerPort()
            cryptoManager.isDeviceKeyAvailableValue = true
            ObserveCloudSyncGateUseCase(
                authManager = FakeAuthManager(authenticated),
                cryptoManager = cryptoManager,
                observeEntitlementStateUseCase =
                    ObserveEntitlementStateUseCase(FakeEntitlementPort(EntitlementState.Entitled())),
                cloudSyncPort = cloudSyncPort,
            ).start(backgroundScope)
            advanceUntilIdle()
            assertEquals(0, cloudSyncPort.count("startListening"))

            val result = realUseCase(uploadLocalFirst = false)
            assertEquals(StartCloudSyncResult.Started, result)

            // The use case must call replay before listen; otherwise the live listener will race
            // remote events that have not yet been applied to Room.
            val syncOrder = cloudSyncPort.calls.filter { it == "syncRemote" || it == "startListening" }
            assertEquals(listOf("syncRemote", "startListening"), syncOrder)
            assertEquals(0, cloudSyncPort.count("syncAll"))
        }
}
