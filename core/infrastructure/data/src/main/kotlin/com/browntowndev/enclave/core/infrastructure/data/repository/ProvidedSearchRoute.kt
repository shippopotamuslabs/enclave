package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.isByokVaultSearchEligible
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Which Provided-search function branch pays for a search call
 * (ENC-1162 routing, ENC-1165 always-proxy). There is no Direct route
 * anymore: the client never calls a search provider directly. When the
 * user vaulted a credential for the search provider, the function runs
 * its BYOK branch with that credential (`credentialId`); otherwise it
 * runs the Provided (metered) branch. The client does not know or care
 * which key paid — the server branches internally.
 */
internal enum class ProvidedSearchRoute {
    ProxyProvided,
    ProxyByok,
    ;

    /**
     * Credential id to send for [ProxyByok], null otherwise. Callers only
     * pass a non-blank id in the `ProxyByok` case by construction (the
     * route requires one), but the guard keeps a malformed marker from
     * ever leaking into the request as a credential.
     */
    fun byokCredentialId(vaultCredentialId: String?): String? =
        when (this) {
            ProxyByok -> vaultCredentialId?.takeIf { it.isNotBlank() }
            ProxyProvided -> null
        }
}

/**
 * Resolves the always-proxy search route (ENC-1165). [byokKeyPresent] is
 * the settings "key present" flag for the provider — after ENC-1165 that
 * flag means a vault marker is stored (settings enrolls instead of
 * storing a device key), so a vaulted-but-cleared marker cannot route to
 * the BYOK branch with a stale credential id.
 */
internal fun resolveProvidedSearchRoute(
    byokKeyPresent: Boolean,
    vaultCredentialId: String?,
    providedSearchRepository: ProvidedSearchRepository?,
): ProvidedSearchRoute =
    if (providedSearchRepository != null &&
        byokKeyPresent &&
        isByokVaultSearchEligible(vaultCredentialId)
    ) {
        ProvidedSearchRoute.ProxyByok
    } else {
        ProvidedSearchRoute.ProxyProvided
    }

/** Whether a BYOK key for the configured search provider is present. */
internal fun SettingsData.byokKeyPresent(): Boolean =
    when (searchProvider) {
        SearchProvider.TAVILY -> tavilyKeyPresent
        SearchProvider.EXA -> exaKeyPresent
    }

/** The vault credential id for the configured search provider, if any. */
internal fun SettingsData.vaultCredentialId(): String? =
    when (searchProvider) {
        SearchProvider.TAVILY -> tavilyVaultCredentialId
        SearchProvider.EXA -> exaVaultCredentialId
    }

/** Distinct tool-error JSON for a proxy failure, by error code. */
internal fun providedProxyErrorJson(error: ProvidedSearchProxyException): String =
    buildJsonObject {
        put("success", false)
        put("error", error.code)
        put("message", error.message ?: error.code)
    }.toString()

/** Resolved proxy inputs for one Provided search call (ENC-1165). */
internal data class ProvidedSearchInputs(
    val repository: ProvidedSearchRepository,
    val byokCredentialId: String?,
)

/**
 * Vault inputs for the selected web-search provider (Tavily/Exa) from
 * [settings]; null when no proxy repository is wired or available, in
 * which case the caller returns [unavailableProvidedResult].
 */
internal suspend fun resolveWebSearchInputs(
    settings: SettingsData,
    providedSearchRepository: ProvidedSearchRepository?,
): ProvidedSearchInputs? {
    val repository = providedSearchRepository?.takeIf { it.isAvailable() } ?: return null
    val byokKeyPresent = settings.byokKeyPresent()
    val vaultCredentialId = settings.vaultCredentialId()
    val route =
        resolveProvidedSearchRoute(
            byokKeyPresent = byokKeyPresent,
            vaultCredentialId = vaultCredentialId,
            providedSearchRepository = repository,
        )
    return ProvidedSearchInputs(repository, route.byokCredentialId(vaultCredentialId))
}

/** Vault inputs for X search from [settings]; null when unavailable. */
internal suspend fun resolveXSearchInputs(
    settings: SettingsData,
    providedSearchRepository: ProvidedSearchRepository?,
): ProvidedSearchInputs? {
    val repository = providedSearchRepository?.takeIf { it.isAvailable() } ?: return null
    val route =
        resolveProvidedSearchRoute(
            byokKeyPresent = settings.xApiKeyPresent,
            vaultCredentialId = settings.xVaultCredentialId,
            providedSearchRepository = repository,
        )
    return ProvidedSearchInputs(repository, route.byokCredentialId(settings.xVaultCredentialId))
}

/** Tool result for the no-proxy-repository (signed-out) case. */
internal fun unavailableProvidedResult(
    toolName: String,
    message: String,
): ToolExecutionResult =
    ToolExecutionResult(
        toolName = toolName,
        resultJson =
            providedProxyErrorJson(
                ProvidedSearchProxyException(
                    ProvidedSearchProxyException.CODE_UNAUTHENTICATED,
                    message,
                ),
            ),
    )

/** Outcome of [executeProvidedSearchCall]: raw JSON or a ready-to-return failure. */
internal sealed interface ProvidedSearchCallOutcome {
    data class Success(
        val resultJson: String,
    ) : ProvidedSearchCallOutcome

    data class Failure(
        val result: ToolExecutionResult,
    ) : ProvidedSearchCallOutcome
}

/**
 * Shared proxy-call plumbing for the web-search, extract and X-search
 * executors: logs and maps [ProvidedSearchProxyException] and
 * network ([UpstreamProviderException]) failures to tool-error JSON,
 * invoking [onFailure] (telemetry) for either. Success returns the raw
 * result JSON for the caller's tool-specific post-processing.
 */
// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun executeProvidedSearchCall(
    toolName: String,
    tag: String,
    loggingPort: LoggingPort,
    proxyLogPrefix: String,
    networkLogPrefix: String,
    onFailure: suspend (errorMessage: String?, errorType: OperationErrorType) -> Unit = { _, _ -> },
    call: suspend () -> String,
): ProvidedSearchCallOutcome =
    try {
        ProvidedSearchCallOutcome.Success(call())
    } catch (e: ProvidedSearchProxyException) {
        loggingPort.warning(tag, "$proxyLogPrefix failed code=${e.code}")
        onFailure(e.message, providedSearchProxyErrorType(e.code))
        ProvidedSearchCallOutcome.Failure(
            ToolExecutionResult(toolName = toolName, resultJson = providedProxyErrorJson(e)),
        )
    } catch (e: UpstreamProviderException) {
        loggingPort.warning(
            tag,
            "$networkLogPrefix failed with network error: ${TelemetryPiiScrubber.scrub(e.message).orEmpty()}",
        )
        onFailure(
            e.message,
            typedSignalOperationErrorType(e) ?: OperationErrorType.NETWORK_OFFLINE,
        )
        ProvidedSearchCallOutcome.Failure(
            ToolExecutionResult(
                toolName = toolName,
                resultJson =
                    providedProxyErrorJson(
                        ProvidedSearchProxyException(
                            ProvidedSearchProxyException.CODE_NETWORK_ERROR,
                            e.message ?: "Network error",
                        ),
                    ),
            ),
        )
    }
