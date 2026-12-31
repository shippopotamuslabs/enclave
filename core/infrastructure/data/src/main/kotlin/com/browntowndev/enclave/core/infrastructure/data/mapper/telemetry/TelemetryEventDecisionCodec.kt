package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.telemetry.CheckTrigger
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.DecisionConfigId
import com.browntowndev.enclave.domain.model.telemetry.DecisionDenialKind
import com.browntowndev.enclave.domain.model.telemetry.DecisionFailureReason
import com.browntowndev.enclave.domain.model.telemetry.DecisionPinning
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.DocumentPathVerdict
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.GateBlockReason
import com.browntowndev.enclave.domain.model.telemetry.GraceOutcome
import com.browntowndev.enclave.domain.model.telemetry.StateTransitionCause
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal fun redactDecisionTraceOutcome(outcome: DecisionTraceOutcome): DecisionTraceOutcome =
    outcome.copy(
        correlationId = TelemetryPayloadRedactor.redact(outcome.correlationId?.value)?.let(::CorrelationId),
        configId = TelemetryPayloadRedactor.redact(outcome.configId?.value)?.let(::DecisionConfigId),
        modelId = TelemetryPayloadRedactor.redact(outcome.modelId?.value)?.let(::TelemetryModelId),
        failureReason = TelemetryPayloadRedactor.redact(outcome.failureReason?.value)?.let(::DecisionFailureReason),
    )

internal fun encodeDecisionTraceOutcome(outcome: DecisionTraceOutcome): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(outcome.eventId.value))
        put("timestampMs", JsonPrimitive(outcome.timestampMs))
        put("point", JsonPrimitive(outcome.point.name))
        put("surface", JsonPrimitive(outcome.surface.name))
        putStringIfPresent("correlationId", outcome.correlationId?.value)
        putEnumIfPresent("entitlementStateKind", outcome.entitlementStateKind)
        putEnumIfPresent("previousStateKind", outcome.previousStateKind)
        putEnumIfPresent("transitionCause", outcome.transitionCause)
        putEnumIfPresent("cacAccess", outcome.cacAccess)
        putEnumIfPresent("probeResult", outcome.probeResult)
        putStringIfPresent("configId", outcome.configId?.value)
        putStringIfPresent("modelId", outcome.modelId?.value)
        putBooleanIfPresent("isLocal", outcome.isLocal)
        putBooleanIfPresent("settled", outcome.settled)
        putEnumIfPresent("pinning", outcome.pinning)
        putEnumIfPresent("verdict", outcome.verdict)
        putEnumIfPresent("trigger", outcome.trigger)
        putLongIfPresent("generation", outcome.generation)
        putIntIfPresent("retryAttempt", outcome.retryAttempt)
        putLongIfPresent("latencyMs", outcome.latencyMs)
        putStringIfPresent("failureReason", outcome.failureReason?.value)
        putEnumIfPresent("graceOutcome", outcome.graceOutcome)
        putEnumIfPresent("denialKind", outcome.denialKind)
        putBooleanIfPresent("gateAllowed", outcome.gateAllowed)
        putEnumIfPresent("gateBlockReason", outcome.gateBlockReason)
    }.toString()

private fun kotlinx.serialization.json.JsonObjectBuilder.putStringIfPresent(key: String, value: String?) {
    if (value != null) put(key, JsonPrimitive(value))
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putEnumIfPresent(key: String, value: Enum<*>?) {
    if (value != null) put(key, JsonPrimitive(value.name))
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putBooleanIfPresent(key: String, value: Boolean?) {
    if (value != null) put(key, JsonPrimitive(value))
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putLongIfPresent(key: String, value: Long?) {
    if (value != null) put(key, JsonPrimitive(value))
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putIntIfPresent(key: String, value: Int?) {
    if (value != null) put(key, JsonPrimitive(value))
}

internal fun decodeDecisionTraceOutcome(payloadJson: String): DecisionTraceOutcome {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return DecisionTraceOutcome(
        eventId = TelemetryEventId(json.string("eventId")),
        timestampMs = json.long("timestampMs"),
        point = json.enumOrNull<DecisionTracePoint>("point") ?: DecisionTracePoint.GATE_ENTRY,
        surface = json.enumOrNull<DecisionSurface>("surface") ?: DecisionSurface.STARTUP_GATE,
        correlationId = json.stringOrNull("correlationId")?.let(::CorrelationId),
        entitlementStateKind = json.enumOrNull<EntitlementStateKind>("entitlementStateKind"),
        previousStateKind = json.enumOrNull<EntitlementStateKind>("previousStateKind"),
        cacAccess = json.enumOrNull<CacAccess>("cacAccess"),
        probeResult = json.enumOrNull<EndpointProbeResult>("probeResult"),
        configId = json.stringOrNull("configId")?.let(::DecisionConfigId),
        modelId = json.stringOrNull("modelId")?.let(::TelemetryModelId),
        isLocal = json.booleanOrNull("isLocal"),
        settled = json.booleanOrNull("settled"),
        pinning = json.enumOrNull<DecisionPinning>("pinning"),
        verdict = json.enumOrNull<DocumentPathVerdict>("verdict"),
        trigger = json.enumOrNull<CheckTrigger>("trigger"),
        generation = json.longOrNull("generation"),
        retryAttempt = json.intOrNull("retryAttempt"),
        latencyMs = json.longOrNull("latencyMs"),
        failureReason = json.stringOrNull("failureReason")?.let(::DecisionFailureReason),
        graceOutcome = json.enumOrNull<GraceOutcome>("graceOutcome"),
        denialKind = json.enumOrNull<DecisionDenialKind>("denialKind"),
        transitionCause = json.enumOrNull<StateTransitionCause>("transitionCause"),
        gateAllowed = json.booleanOrNull("gateAllowed"),
        gateBlockReason = json.enumOrNull<GateBlockReason>("gateBlockReason"),
    )
}

private inline fun <reified T : Enum<T>> JsonObject.enumOrNull(key: String): T? {
    val raw = stringOrNull(key) ?: return null
    return enumValues<T>().firstOrNull { it.name == raw }
}
