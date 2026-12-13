package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.cac.CacConnectionTesterPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tests a candidate CAC daemon connection (ENC-387): configure check, then
 * exactly one adapter attempt (handshake + env.list). Single attempt by
 * policy — the daemon throttles repeated auth failures, so retrying a
 * rejected password only deepens the throttle; the user edits and presses
 * Test again deliberately.
 *
 * The configure check reads only presence (stored URL from [SettingsPort],
 * stored password via [CacCredentialPort]); the secret value itself is
 * re-resolved by the infrastructure adapter at call time and is never
 * forwarded by this use case beyond the caller's entered draft.
 */
@Singleton
class TestCacConnectionUseCase
    @Inject
    constructor(
        private val settingsPort: SettingsPort,
        private val credentialPort: CacCredentialPort,
        private val testerPort: CacConnectionTesterPort,
    ) {
        suspend operator fun invoke(request: CacConnectionTestRequest): CacConnectionTestResult {
            val effectiveUrl = effectiveUrl(request)
            val hasPassword =
                !request.enteredPassword.isNullOrBlank() ||
                    !credentialPort.getCacMcpPassword().isNullOrBlank()
            val result =
                if (effectiveUrl.isBlank() || !hasPassword) {
                    CacConnectionTestResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
                } else {
                    testerPort.testConnection(request)
                }
            return result
        }

        private suspend fun effectiveUrl(request: CacConnectionTestRequest): String {
            val draft = request.url?.takeIf { it.isNotBlank() }
            val url =
                draft ?: settingsPort.settingsFlow
                    .first()
                    .cacConfig.daemonUrl
            return url
        }
    }
