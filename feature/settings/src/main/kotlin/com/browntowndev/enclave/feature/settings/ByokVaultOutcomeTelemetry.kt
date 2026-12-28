package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import java.util.Locale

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

/** Bounded telemetry segment for a provider: the lowercased enum name. */
internal fun ApiProvider.telemetryCode(): String = name.lowercase(Locale.ROOT)

/**
 * Bounded blocked-save detail (ENC-1168). Fixed order:
 * `reason=<code>;provider=<code>;row=<shape>`. The provider segment is
 * the bounded [ApiProvider] enum name, never display text or user input.
 */
internal fun vaultSaveBlockedErrorMessage(
    reasonCode: VaultBlockedReason,
    provider: ApiProvider,
    rowShapeCode: VaultRowShape,
): String = "reason=${reasonCode.code};provider=${provider.telemetryCode()};row=${rowShapeCode.code}"

/**
 * Bounded vault failure detail (ENC-1168). Fixed order:
 * `reason=<code>[;provider=<code>];error=<code>`. The provider segment
 * is included iff [provider] is non-null (the delete outcome passes
 * null when no provider resolved). A legacy migration failure
 * (ENC-1172) appends `;step=<step>;migration=legacy_device_credential`;
 * non-migration failures pass no step and stay byte-identical.
 */
internal fun vaultFailureErrorMessage(
    reasonCode: VaultFailureReason,
    provider: ApiProvider?,
    errorType: OperationErrorType,
    step: VaultMigrationStep? = null,
): String =
    "reason=${reasonCode.code}" +
        (provider?.let { ";provider=${it.telemetryCode()}" } ?: "") +
        ";error=${errorType.code}" +
        (step?.let { ";step=${it.code};migration=$LEGACY_DEVICE_CREDENTIAL_CODE" } ?: "")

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
        errorMessage: String,
        warningPrefix: String = "Failed to emit vault operation outcome $operationName",
    ) {
        operationOutcomeEmitter.emitFailure(
            tag = BYOK_VAULT_LOG_TAG,
            warningPrefix = warningPrefix,
            operationName = operationName,
            failureClass = FailureClassification.EXPECTED,
            errorType = errorType,
            errorMessage = errorMessage,
        )
    }

    suspend fun emitBlockedSave(blocked: BlockedSaveReason) {
        emitVaultFailure(
            operationName = VAULT_SAVE_BLOCKED_OPERATION,
            errorType = blocked.errorType,
            errorMessage =
                vaultSaveBlockedErrorMessage(
                    reasonCode = blocked.reasonCode,
                    provider = blocked.provider,
                    rowShapeCode = blocked.rowShape,
                ),
        )
    }

    suspend fun emitSaveFailure(
        reasonCode: VaultFailureReason,
        error: Throwable,
        provider: ApiProvider,
        step: VaultMigrationStep? = null,
    ) {
        val errorType = vaultFailureErrorType(error)
        emitVaultFailure(
            operationName = VAULT_SAVE_OPERATION,
            errorType = errorType,
            errorMessage = vaultFailureErrorMessage(reasonCode, provider, errorType, step),
        )
    }

    /** ENC-1172: a legacy-row migration that saved successfully. */
    suspend fun emitMigrationSuccess() {
        operationOutcomeEmitter.emitSuccess(
            tag = BYOK_VAULT_LOG_TAG,
            warningPrefix = "Failed to emit vault operation outcome $VAULT_SAVE_OPERATION",
            operationName = VAULT_SAVE_OPERATION,
            detailMessage = "migration=$LEGACY_DEVICE_CREDENTIAL_CODE",
        )
    }

    suspend fun emitDeleteFailure(
        error: Throwable,
        provider: ApiProvider?,
    ) {
        val errorType = vaultFailureErrorType(error)
        emitVaultFailure(
            operationName = VAULT_DELETE_OPERATION,
            errorType = errorType,
            errorMessage =
                vaultFailureErrorMessage(
                    VaultFailureReason.DELETE_FAILED,
                    provider,
                    errorType,
                ),
        )
    }

    /**
     * ENC-1185: a connection-test Result failure. The error type uses the
     * settings mapping (not the vault HTTP-status mapping) so the Result
     * path records the same type the launch handler records for a thrown
     * failure; the detail carries no provider segment.
     */
    suspend fun emitConnectionTestFailure(
        error: Throwable,
        operationName: String,
    ) {
        val errorType = settingsFailureErrorType(error)
        emitVaultFailure(
            operationName = operationName,
            errorType = errorType,
            errorMessage = vaultFailureErrorMessage(VaultFailureReason.CONNECTION_TEST_FAILED, null, errorType),
            warningPrefix = "Failed to emit operation outcome $operationName",
        )
    }
}
