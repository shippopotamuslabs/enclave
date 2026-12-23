package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal fun redactProviderMetric(metric: ProviderMetric): ProviderMetric =
    metric.copy(
        provider = TelemetryPayloadRedactor.redact(metric.provider).orEmpty(),
        metricName = TelemetryPayloadRedactor.redact(metric.metricName).orEmpty(),
        baseUrl = TelemetryPayloadRedactor.redact(metric.baseUrl),
    )

internal fun encodeProviderMetric(metric: ProviderMetric): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(metric.eventId))
        put("timestampMs", JsonPrimitive(metric.timestampMs))
        put("provider", JsonPrimitive(metric.provider))
        put("metricName", JsonPrimitive(metric.metricName))
        put("metricValue", JsonPrimitive(metric.metricValue))
        put("severity", JsonPrimitive(metric.severity.name))
        metric.baseUrl?.let { put("baseUrl", JsonPrimitive(it)) }
    }.toString()

internal fun decodeProviderMetric(payloadJson: String): ProviderMetric {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return ProviderMetric(
        eventId = json.string("eventId"),
        timestampMs = json.long("timestampMs"),
        provider = json.string("provider"),
        metricName = json.string("metricName"),
        metricValue = json.double("metricValue"),
        severity = TelemetrySeverity.valueOf(json.string("severity")),
        baseUrl = json.stringOrNull("baseUrl"),
    )
}
