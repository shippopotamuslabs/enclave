package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.TelemetryToolName
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import java.util.UUID

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun TelemetryEventPort?.emitToolExecutionOutcome(
    startedAtMs: Long,
    toolName: String,
    success: Boolean,
    provider: String? = null,
    modelId: String? = null,
    // ENC-312: expected tool failures (returned success:false values, network
    // errors) are WARNING; only unexpected failures are stamped ERROR by callers.
    severity: TelemetrySeverity = if (success) TelemetrySeverity.INFO else TelemetrySeverity.WARNING,
    // ENC-843: bounded error taxonomy from the caller's typed failure signal;
    // null leaves the emitter default (unknown).
    errorType: OperationErrorType? = null,
    // ENC-315: surface emit failures once via the caller's logging port.
    loggingPort: LoggingPort? = null,
) {
    val port = this ?: return
    val completedAtMs = System.currentTimeMillis()
    suspendRunCatching {
        port.emitToolOutcome(
            ToolOutcome(
                eventId = TelemetryEventId(UUID.randomUUID().toString()),
                timestampMs = completedAtMs,
                toolName = TelemetryToolName(telemetryToolName(toolName)),
                latencyMs = (completedAtMs - startedAtMs).coerceAtLeast(0),
                success = success,
                severity = severity,
                provider = provider?.let(::TelemetryProviderName),
                modelId = modelId?.let(::TelemetryModelId),
                errorType = errorType,
            ),
        )
    }.onFailure { error ->
        loggingPort?.warning(
            "ToolOutcomeTelemetry",
            "Failed to emit tool outcome telemetry: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
        )
    }
}

internal fun telemetryToolName(rawToolName: String): String =
    when (rawToolName) {
        ToolDefinition.WEB_SEARCH.name -> "search"
        ToolDefinition.WEB_EXTRACT.name -> "extract"
        else -> rawToolName.removePrefix("web_")
    }

// Failure conventions: {"success":false,...} results, and error-coded soft
// failures such as the CAC family's {"error":<code>,"message":<text>} (ENC-395),
// whose error value is the failure code recorded in telemetry.
internal fun toolResultIndicatesFailure(resultJson: String): Boolean =
    resultJson.contains("\"success\":false") || !toolResultErrorMessage(resultJson).isNullOrEmpty()

internal fun toolResultErrorMessage(resultJson: String): String? {
    val marker = "\"error\":\""
    val start = resultJson.indexOf(marker)
    if (start < 0) return null
    val valueStart = start + marker.length
    val valueEnd = resultJson.indexOf('"', valueStart)
    if (valueEnd < 0) return null
    return resultJson.substring(valueStart, valueEnd)
}
