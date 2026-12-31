package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import java.util.Locale

/** Bounded telemetry segment for a provider: the lowercased enum name. */
internal fun ApiProvider.telemetryCode(): String = name.lowercase(Locale.ROOT)

/** Bounded model-discovery failure detail (ENC-1171): `model_discovery_failed;provider=<code>`. */
internal fun modelDiscoveryFailedErrorMessage(provider: ApiProvider): String =
    "model_discovery_failed;provider=${provider.telemetryCode()}"

/** Shared discovery failure handling (ENC-1171): expected failure with the bounded discovery detail. */
internal fun ViewModelErrorHandler.handleModelDiscoveryFailure(
    operationName: String,
    userMessage: String,
    cause: Throwable,
    provider: ApiProvider?,
) {
    handleExpected(
        operationName = operationName,
        userMessage = userMessage,
        cause = cause,
        errorType = discoveryFailureErrorType(cause),
        devMessage = provider?.let(::modelDiscoveryFailedErrorMessage) ?: "model_discovery_failed",
    )
}

/** Single discovery fetch shared by the generic lifecycle and BYOK fetch paths. */
internal suspend fun fetchDiscoveredApiModels(
    apiProviderUseCases: SettingsApiProviderUseCases,
    request: ApiModelDiscoveryRequest,
): ApiModelDiscoveryResult = apiProviderUseCases.discoverApiModels(request)
