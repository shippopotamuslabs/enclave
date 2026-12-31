package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.unwrapDekWithFallback
import javax.inject.Inject

/**
 * Unlocks an existing vault by deriving a transient KEK from [password] + [salt], unwrapping the
 * Data Encryption Key (DEK) from [wrappedDek], and caching the DEK in [CryptoManagerPort].
 *
 * - Wrong password → `unwrapDek` fails (typically with `AEADBadTagException`) → `Result.failure`.
 * - On failure, no key is cached and no side effects are persisted.
 */
open class UnlockVaultUseCase
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
    ) {
        open suspend operator fun invoke(
            password: String,
            salt: ByteArray,
            wrappedDek: ByteArray,
            kdfIterations: Int = CryptoManagerPort.CURRENT_KDF_ITERATIONS,
        ): Result<Unit> {
            // ENC-356 slice D: stored iteration count first, then the other known generation,
            // so legacy 100k vaults and crash-interrupted rewraps both unlock. A wrong
            // password exhausts the candidates and fails without persisting anything.
            val dek =
                cryptoManager
                    .unwrapDekWithFallback(password, salt, kdfIterations, wrappedDek)
                    .getOrElse {
                        cryptoManager.clearKey()
                        return Result.failure(it)
                    }.first
            cryptoManager.cacheDek(dek).getOrElse {
                cryptoManager.clearKey()
                return Result.failure(it)
            }
            return Result.success(Unit)
        }
    }
