package com.browntowndev.enclave.application.usecase.sync

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Startup cloud-sync gate (ENC-786): observes auth, vault, and entitlement
 * state for the lifetime of [scope] and stops encrypted Firestore sync
 * whenever continuing it would be unsafe. Listener **start** is owned by
 * [com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase]
 * so unlock/adopt paths do not race this gate.
 *
 * Only [EntitlementState.NotEntitled] stops sync on entitlement grounds;
 * [EntitlementState.Checking] and [EntitlementState.Error] keep the existing
 * retryable-error behavior and [EntitlementState.SignedOut] keeps the existing sign-in gate.
 */
class ObserveCloudSyncGateUseCase
    @Inject
    constructor(
        private val authManager: AuthManagerPort,
        private val cryptoManager: CryptoManagerPort,
        private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        private val cloudSyncPort: CloudSyncPort,
    ) {
        fun start(scope: CoroutineScope) {
            scope.launch {
                combine(
                    authManager.authState,
                    cryptoManager.isVaultUnlocked,
                    observeEntitlementStateUseCase(),
                ) { authState, isUnlocked, entitlementState ->
                    Triple(authState, isUnlocked, entitlementState)
                }.collect { (authState, isUnlocked, entitlementState) ->
                    onAuthAndVaultStateChanged(
                        authState = authState,
                        isVaultUnlocked = isUnlocked,
                        entitlementState = entitlementState,
                    )
                }
            }
        }

        internal fun onAuthAndVaultStateChanged(
            authState: AuthState,
            isVaultUnlocked: Boolean,
            entitlementState: EntitlementState,
        ) {
            if (entitlementState is EntitlementState.NotEntitled) {
                cloudSyncPort.stopListening()
                return
            }
            when (authState) {
                is AuthState.Authenticated -> {
                    if (!isVaultUnlocked) {
                        cloudSyncPort.stopListening()
                    }
                }
                is AuthState.Unauthenticated -> {
                    cloudSyncPort.stopListening()
                }
                else -> Unit
            }
        }
    }
