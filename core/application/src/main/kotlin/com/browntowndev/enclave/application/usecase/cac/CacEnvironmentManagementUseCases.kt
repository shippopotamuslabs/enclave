package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentValidationError
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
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
            return try {
                CacEnvironmentResult.Success(port.saveEnvironmentDraft(normalized))
            } catch (error: CacRemoteException) {
                CacEnvironmentResult.RemoteFailure(error)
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
            if (normalizedName.isEmpty()) {
                return CacEnvironmentResult.InvalidInput
            }
            return try {
                val summary = port.getEnvironmentForApproval(normalizedName)
                if (summary != null) {
                    CacEnvironmentResult.Success(summary)
                } else {
                    CacEnvironmentResult.NotFound
                }
            } catch (error: CacRemoteException) {
                CacEnvironmentResult.RemoteFailure(error)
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
        ): CacEnvironmentResult<CacEnvironmentApprovalSummary> {
            val normalizedName = name.trim()
            val normalizedToken = expectedRevisionToken.trim()
            if (normalizedName.isEmpty() || normalizedToken.isEmpty()) {
                return CacEnvironmentResult.InvalidInput
            }
            return try {
                CacEnvironmentResult.Success(
                    port.approveEnvironment(
                        name = normalizedName,
                        expectedRevisionToken = normalizedToken,
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) {
                CacEnvironmentResult.RevisionMismatch
            } catch (error: CacRemoteException) {
                CacEnvironmentResult.RemoteFailure(error)
            }
        }
    }

class PublishCacEnvironmentUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentResult<CacEnvironmentApprovalSummary> {
            val normalizedName = name.trim()
            val normalizedToken = expectedRevisionToken.trim()
            if (normalizedName.isEmpty() || normalizedToken.isEmpty()) {
                return CacEnvironmentResult.InvalidInput
            }
            return try {
                CacEnvironmentResult.Success(
                    port.publishEnvironment(
                        name = normalizedName,
                        expectedRevisionToken = normalizedToken,
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) {
                CacEnvironmentResult.RevisionMismatch
            } catch (error: CacRemoteException) {
                CacEnvironmentResult.RemoteFailure(error)
            }
        }
    }

class ListCacEnvironmentSummariesUseCase
    @Inject
    constructor(
        private val port: CacEnvironmentManagementPort,
    ) {
        suspend operator fun invoke(): CacEnvironmentResult<List<CacEnvironmentApprovalSummary>> =
            try {
                CacEnvironmentResult.Success(port.listEnvironments())
            } catch (error: CacRemoteException) {
                CacEnvironmentResult.RemoteFailure(error)
            }
    }
