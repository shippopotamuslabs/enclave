package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.application.port.security.unwrapDekWithFallback
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/**
 * Unlocks an existing vault by deriving a transient KEK from [password] + [salt], unwrapping the
 * Data Encryption Key (DEK) from [wrappedDek], caching the DEK in [CryptoManagerPort], and
 * re-populating the API key cache so providers can fetch their plaintext keys.
 *
 * - Wrong password → `unwrapDek` fails (typically with `AEADBadTagException`) → `Result.failure`.
 * - On failure, no key is cached and no side effects are persisted.
 */
open class UnlockVaultUseCase
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
        private val apiModelRepository: ApiModelPort,
        private val apiKeyProvider: ApiKeyProviderPort,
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

            return try {
                val credentials = apiModelRepository.getAllCredentials()
                credentials.forEach { cred ->
                    // ENC-557: enrolled (vault-marker) rows carry no device key, so
                    // unlock never decrypts or re-populates the API key cache for
                    // them. The marker alias is the identity; the key lives only
                    // in the server vault.
                    if (ByokVaultCredentialMarker.vaultCredentialIdFromAlias(cred.credentialAlias) != null) {
                        return@forEach
                    }
                    val encryptedKey = cred.encryptedApiKey ?: return@forEach
                    restoreApiKey(
                        credentialAlias = cred.credentialAlias,
                        encryptedKey = encryptedKey,
                        credentialIdValue = cred.id.value,
                    )
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cryptoManager.clearKey()
                Result.failure(e)
            }
        }

        private fun restoreApiKey(
            credentialAlias: String,
            encryptedKey: ByteArray,
            credentialIdValue: String,
        ) {
            // ENC-356 slice D: AAD-bound per-credential context first, legacy
            // null-AAD blobs second, so pre-D rows stay readable.
            cryptoManager
                .decryptLegacyFallback(
                    encryptedKey,
                    VaultAadContexts.apiCredentialsEncryptedApiKey(credentialIdValue),
                ).getOrNull()
                ?.let { plaintext ->
                    apiKeyProvider.saveApiKey(credentialAlias, plaintext)
                }
        }
    }
