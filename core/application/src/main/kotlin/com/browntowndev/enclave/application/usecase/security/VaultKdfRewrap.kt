package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import com.browntowndev.enclave.application.port.security.encodeSalt
import com.browntowndev.enclave.application.port.security.parseSalt
import com.browntowndev.enclave.application.port.security.unwrapDekWithFallback
import com.browntowndev.enclave.domain.util.suspendRunCatching

/**
 * ENC-356 slice D KDF upgrade: after a successful unlock whose stored parameters are not yet
 * at [CryptoManagerPort.CURRENT_KDF_ITERATIONS] (legacy 100k vaults and crash-interrupted
 * rewraps), re-wrap the DEK at the current iteration count over the SAME salt bytes and
 * persist the new salt string + wrapped blob locally (one atomic store update where the
 * store supports it) plus one cloud vault-metadata upload (single Firestore set).
 *
 * Crash safety: the salt bytes never change in a rewrap, only the declared iteration count
 * and the wrapped blob. Any interleaving of old/new values still unlocks because
 * [CryptoManagerPort.unwrapDekWithFallback] tries both known generations. Wrong passwords
 * never reach this code: callers invoke it only after a successful unwrap, and internally
 * it re-unwraps with the fallback before writing anything.
 *
 * Failures are swallowed (returns false): the unlock that triggered the rewrap already
 * succeeded, and the legacy material remains valid for the next attempt.
 */
// ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun rewrapVaultIfNeeded(
    cryptoManager: CryptoManagerPort,
    vaultMetadataPort: VaultMetadataPort,
    uploadCloudMetadata: suspend (VaultMetadata) -> Result<Unit>,
    password: String,
    saltBase64: String,
    wrappedBase64: String,
): Boolean =
    suspendRunCatching {
        val parsed = cryptoManager.parseSalt(saltBase64)
        val wrappedBytes = cryptoManager.decodeBase64(wrappedBase64)
        val currentKek =
            cryptoManager
                .deriveKek(password, parsed.salt, CryptoManagerPort.CURRENT_KDF_ITERATIONS)
                .getOrThrow()
        val currentUnwrap = cryptoManager.unwrapDek(wrappedBytes, currentKek)
        if (parsed.iterations == CryptoManagerPort.CURRENT_KDF_ITERATIONS && currentUnwrap.isSuccess) {
            return@suspendRunCatching false
        }
        val dek =
            currentUnwrap.getOrElse {
                cryptoManager
                    .unwrapDekWithFallback(password, parsed.salt, parsed.iterations, wrappedBytes)
                    .getOrThrow()
                    .first
            }
        val newKek =
            cryptoManager
                .deriveKek(password, parsed.salt, CryptoManagerPort.CURRENT_KDF_ITERATIONS)
                .getOrThrow()
        val newWrapped = cryptoManager.wrapDek(dek, newKek).getOrThrow()
        val newSaltBase64 = cryptoManager.encodeSalt(parsed.salt)
        val newWrappedBase64 = cryptoManager.encodeBase64(newWrapped)
        vaultMetadataPort.saveSaltAndWrappedDek(newSaltBase64, newWrappedBase64)
        runCatching {
            uploadCloudMetadata(
                VaultMetadata(
                    salt = newSaltBase64,
                    verification = vaultMetadataPort.getVaultVerificationData(),
                    wrappedDek = newWrappedBase64,
                ),
            ).getOrThrow()
        }
        true
    }.getOrDefault(false)
