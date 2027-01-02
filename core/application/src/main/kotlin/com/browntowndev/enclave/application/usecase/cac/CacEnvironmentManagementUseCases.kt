package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentValidationError
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.isValidEnvironmentName
import com.browntowndev.enclave.domain.model.cac.isValidGitHubRepoSlug
import com.browntowndev.enclave.domain.model.cac.validateEnvironmentDraft
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Unified typed outcome for CAC environment management operations (ENC-814).
 */
sealed interface CacEnvironmentResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : CacEnvironmentResult<T>

    data class Invalid(
        val errors: List<CacEnvironmentValidationError>,
    ) : CacEnvironmentResult<Nothing>

    data object InvalidInput : CacEnvironmentResult<Nothing>

    data object NotFound : CacEnvironmentResult<Nothing>

    data object RevisionMismatch : CacEnvironmentResult<Nothing>

    data class RemoteFailure(
        val error: CacRemoteException,
    ) : CacEnvironmentResult<Nothing>
}

private suspend fun <T> runEnvironmentCall(block: suspend () -> CacEnvironmentResult<T>): CacEnvironmentResult<T> =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalStateException) {
        CacEnvironmentResult.RevisionMismatch
    } catch (error: CacRemoteException) {
        CacEnvironmentResult.RemoteFailure(error)
    }

private suspend fun runRevisionBoundAction(
    name: String,
    expectedRevisionToken: String,
    action: suspend (normalizedName: String, normalizedToken: String) -> CacEnvironmentApprovalSummary,
): CacEnvironmentResult<CacEnvironmentApprovalSummary> {
    val normalizedName = name.trim()
    val normalizedToken = expectedRevisionToken.trim()
    if (!isValidEnvironmentName(normalizedName) || normalizedToken.isEmpty()) {
        return CacEnvironmentResult.InvalidInput
    }
    return runEnvironmentCall {
        CacEnvironmentResult.Success(action(normalizedName, normalizedToken))
    }
}

class SaveCacEnvironmentDraftUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(draft: CacEnvironmentDraft): CacEnvironmentResult<CacEnvironmentApprovalSummary> {
            val normalized = draft.normalized()
            val errors = validateEnvironmentDraft(normalized)
            if (errors.isNotEmpty()) {
                return CacEnvironmentResult.Invalid(errors)
            }
            return runEnvironmentCall {
                CacEnvironmentResult.Success(port.saveEnvironmentDraft(normalized))
            }
        }
    }

class GetCacEnvironmentForApprovalUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(name: String): CacEnvironmentResult<CacEnvironmentApprovalSummary> {
            val normalizedName = name.trim()
            if (!isValidEnvironmentName(normalizedName)) {
                return CacEnvironmentResult.InvalidInput
            }
            return runEnvironmentCall {
                val summary = port.getEnvironmentForApproval(normalizedName)
                if (summary != null) {
                    CacEnvironmentResult.Success(summary)
                } else {
                    CacEnvironmentResult.NotFound
                }
            }
        }
    }

class ApproveCacEnvironmentUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentResult<CacEnvironmentApprovalSummary> =
            runRevisionBoundAction(name, expectedRevisionToken, port::approveEnvironment)
    }

class PublishCacEnvironmentUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentResult<CacEnvironmentApprovalSummary> =
            runRevisionBoundAction(name, expectedRevisionToken, port::publishEnvironment)
    }

class BindCacEnvironmentRepoUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(
            name: String,
            repoSlug: String,
        ): CacEnvironmentResult<CacEnvironmentApprovalSummary> {
            val normalizedName = name.trim()
            val normalizedRepo = repoSlug.trim()
            if (!isValidEnvironmentName(normalizedName)) {
                return CacEnvironmentResult.InvalidInput
            }
            if (!isValidGitHubRepoSlug(normalizedRepo)) {
                return CacEnvironmentResult.Invalid(listOf(CacEnvironmentValidationError.INVALID_REPO_SLUG))
            }
            return runEnvironmentCall {
                CacEnvironmentResult.Success(port.createEnvironment(normalizedName, normalizedRepo))
            }
        }
    }

class ListCacEnvironmentSummariesUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(): CacEnvironmentResult<List<CacEnvironmentApprovalSummary>> =
            runEnvironmentCall {
                CacEnvironmentResult.Success(port.listEnvironments())
            }
    }

class ListCacEnvironmentBranchesUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(name: String): CacEnvironmentResult<CacEnvironmentBranchList> {
            val normalizedName = name.trim()
            if (!isValidEnvironmentName(normalizedName)) {
                return CacEnvironmentResult.InvalidInput
            }
            return runEnvironmentCall {
                CacEnvironmentResult.Success(port.listEnvironmentBranches(normalizedName))
            }
        }
    }
