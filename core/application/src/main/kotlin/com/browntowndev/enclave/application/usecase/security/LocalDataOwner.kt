package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.SettingsPort
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Single owner of the persisted local-data owner uid (ENC-1372).
 *
 * The owner is the account whose local data currently lives on this device. It is
 * stored in the existing DataStore-backed [SettingsPort] (no Room schema change) so
 * it survives process death and sign-out. Both sign-in paths (MainViewModel and
 * Settings) and the cold-start gate read the owner from here instead of capturing
 * an in-memory previous uid, which dies with the process.
 */
open class LocalDataOwner
    @Inject
    constructor(
        private val settingsPort: SettingsPort,
    ) {
        open suspend fun ownerUid(): String? = settingsPort.settingsFlow.first().localDataOwnerUid

        open suspend fun setOwnerUid(uid: String) = settingsPort.updateLocalDataOwnerUid(uid)

        open suspend fun clearOwnerUid() = settingsPort.updateLocalDataOwnerUid(null)

        /** True when [signedInUid] is not the persisted owner but an owner exists. */
        open suspend fun isAccountSwitch(signedInUid: String): Boolean {
            val owner = ownerUid()
            return owner != null && owner != signedInUid
        }
    }
