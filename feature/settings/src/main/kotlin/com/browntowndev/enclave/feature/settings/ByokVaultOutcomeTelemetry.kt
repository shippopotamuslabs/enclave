package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.BlockedSaveReason
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/** ENC-1168: bounded vault failure reason codes, typed (round 5). */
internal enum class VaultFailureReason(
    val code: String,
) {
    ENROLL_FAILED("vault_enroll_failed"),
    SAVE_FAILED("vault_save_failed"),
    DELETE_FAILED("vault_delete_failed"),
    CONNECTION_TEST_FAILED("connection_test_failed"),
}

/** ENC-1172: bounded legacy-migration step codes, typed mirroring [VaultFailureReason]. */
internal enum class VaultMigrationStep(
    val code: String,
) {
    ENROLL("enroll"),
    REPOINT("repoint"),
    LEGACY_DELETE("legacy_delete"),
}

/** ENC-1168: bounded operation names for vault-save telemetry. */
internal const val VAULT_SAVE_BLOCKED_OPERATION = "settings.provider.vault_save.blocked"
internal const val VAULT_SAVE_OPERATION = "settings.provider.vault_save"
internal const val VAULT_DELETE_OPERATION = "settings.provider.vault_delete"

/** Bounded vault failure error type (ENC-1168): HTTP status of a provided-inference failure, else UNKNOWN. */
internal fun vaultFailureErrorType(error: Throwable): OperationErrorType =
    OperationErrorType.fromHttpStatus((error as? ProvidedInferenceException)?.httpStatus)

/**
 * Vault outcome emission (ENC-1168): the single owner for vault
 * failure/blocked outcomes, emitted through the shared
 * [OperationOutcomeEmitter]. Logging and sheet-error state for a
 * save failure stay with the coordinator that owns them.
 */
internal class ByokVaultOutcomeEmitter(
    private val operationOutcomeEmitter: OperationOutcomeEmitter,
) {
    private suspend fun emitVaultFailure(
        operationName: String,
        errorType: OperationErrorType,
        warningPrefix: String = "Failed to emit vault operation outcome $operationName",
    ) {
        operationOutcomeEmitter.emitFailure(
            tag = BYOK_VAULT_LOG_TAG,
            warningPrefix = warningPrefix,
            operationName = operationName,
            errorType = errorType,
        )
    }

    suspend fun emitBlockedSave(blocked: BlockedSaveReason) {
        emitVaultFailure(
            operationName = VAULT_SAVE_BLOCKED_OPERATION,
            errorType = blocked.errorType,
        )
    }

    suspend fun emitSaveFailure(error: Throwable) {
        emitVaultFailure(
            operationName = VAULT_SAVE_OPERATION,
            errorType = vaultFailureErrorType(error),
        )
    }

    /** ENC-1172: a legacy-row migration that saved successfully. */
    suspend fun emitMigrationSuccess() {
        operationOutcomeEmitter.emitSuccess(
            tag = BYOK_VAULT_LOG_TAG,
            warningPrefix = "Failed to emit vault operation outcome $VAULT_SAVE_OPERATION",
            operationName = VAULT_SAVE_OPERATION,
        )
    }

    suspend fun emitDeleteFailure(error: Throwable) {
        emitVaultFailure(
            operationName = VAULT_DELETE_OPERATION,
            errorType = vaultFailureErrorType(error),
        )
    }

    /**
     * ENC-1185: a connection-test Result failure. The error type uses the
     * settings mapping (not the vault HTTP-status mapping) so the Result
     * path records the same type the launch handler records for a thrown
     * failure.
     */
    suspend fun emitConnectionTestFailure(
        error: Throwable,
        operationName: String,
    ) {
        emitVaultFailure(
            operationName = operationName,
            errorType = settingsFailureErrorType(error),
            warningPrefix = "Failed to emit operation outcome $operationName",
        )
    }
}
