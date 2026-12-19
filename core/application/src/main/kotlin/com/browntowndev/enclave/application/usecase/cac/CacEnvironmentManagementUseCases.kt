package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraftError
import com.browntowndev.enclave.domain.model.cac.validateEnvironmentDraft
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome for saving a Workbench environment draft (ENC-814). */
sealed interface SaveCacEnvironmentResult {
    data class Saved(
        val summary: CacEnvironmentApprovalSummary,
    ) : SaveCacEnvironmentResult

    data class Invalid(
        val error: CacEnvironmentDraftError,
    ) : SaveCacEnvironmentResult
}

/** Validates and persists an environment draft via [CacEnvironmentManagementPort]. */
@Singleton
class SaveCacEnvironmentUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(draft: CacEnvironmentDraft): SaveCacEnvironmentResult {
            val validationError = validateEnvironmentDraft(draft)
            if (validationError != null) {
                return SaveCacEnvironmentResult.Invalid(validationError)
            }
            return SaveCacEnvironmentResult.Saved(
                port.saveEnvironment(
                    draft.copy(
                        name = draft.name.trim(),
                        repoSlug = draft.repoSlug.trim(),
                    ),
                ),
            )
        }
    }

/** Fetches an environment revision (script, hash, compute size, status) for Workbench review. */
@Singleton
class GetCacEnvironmentForApprovalUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(name: String): CacEnvironmentApprovalSummary? {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return null
            return port.getEnvironmentForApproval(trimmed)
        }
    }

/** Approves a reviewed environment revision bound to its exact [expectedScriptHash]. */
@Singleton
class ApproveCacEnvironmentUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(
            name: String,
            expectedScriptHash: String,
        ): CacEnvironmentApprovalSummary {
            val trimmedName = name.trim()
            val trimmedHash = expectedScriptHash.trim()
            require(trimmedName.isNotEmpty()) { "Environment name must not be blank" }
            require(trimmedHash.isNotEmpty()) { "Expected script hash must not be blank" }
            return port.approveEnvironment(trimmedName, trimmedHash)
        }
    }
