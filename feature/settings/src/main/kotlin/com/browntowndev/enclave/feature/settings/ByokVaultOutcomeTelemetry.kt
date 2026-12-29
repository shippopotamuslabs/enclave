package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/** ENC-1168: the one shared code for a legacy on-device credential row, named by both taxonomies. */
internal const val LEGACY_DEVICE_CREDENTIAL_CODE = "legacy_device_credential"

/** Bounded blocked-save reason codes (ENC-1168): typed codes mirroring [OperationErrorType]. */
internal enum class VaultBlockedReason(
    val code: String,
    val errorType: OperationErrorType,
) {
    AUTH_UNAUTHENTICATED("auth_unauthenticated", OperationErrorType.AUTH_UNAUTHENTICATED),
    PROVIDER_UNSUPPORTED("byok_vault_provider_unsupported", OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED),
    DEVICE_KEY_RETIRED("device_key_retired", OperationErrorType.UNKNOWN),
}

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

/** ENC-1168: bounded row-shape codes (separate from reason codes even where equal), typed (round 5). */
internal enum class VaultRowShape(
    val code: String,
) {
    VAULTED_CREDENTIAL("vaulted_credential"),
    LEGACY_DEVICE_CREDENTIAL(LEGACY_DEVICE_CREDENTIAL_CODE),
    NEW_CREDENTIAL("new_credential"),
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
