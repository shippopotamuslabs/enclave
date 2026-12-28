package com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry

import com.browntowndev.enclave.core.infrastructure.data.util.stringOrNull
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.TelemetryBaseUrl
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.model.telemetry.TelemetryMetricName
import com.browntowndev.enclave.domain.model.telemetry.TelemetryProviderName
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

internal fun redactProviderMetric(metric: ProviderMetric): ProviderMetric =
    metric.copy(
        provider = TelemetryProviderName(TelemetryPayloadRedactor.redact(metric.provider.value).orEmpty()),
        metricName = TelemetryMetricName(TelemetryPayloadRedactor.redact(metric.metricName.value).orEmpty()),
        baseUrl = TelemetryPayloadRedactor.redact(metric.baseUrl?.value)?.let(::TelemetryBaseUrl),
    )

internal fun encodeProviderMetric(metric: ProviderMetric): String =
    buildJsonObject {
        put("eventId", JsonPrimitive(metric.eventId.value))
        put("timestampMs", JsonPrimitive(metric.timestampMs))
        put("provider", JsonPrimitive(metric.provider.value))
        put("metricName", JsonPrimitive(metric.metricName.value))
        put("metricValue", JsonPrimitive(metric.metricValue))
        put("severity", JsonPrimitive(metric.severity.name))
        metric.baseUrl?.let { put("baseUrl", JsonPrimitive(it.value)) }
    }.toString()

internal fun decodeProviderMetric(payloadJson: String): ProviderMetric {
    val json = telemetryJson.parseToJsonElement(payloadJson).jsonObject
    return ProviderMetric(
        eventId = TelemetryEventId(json.string("eventId")),
        timestampMs = json.long("timestampMs"),
        provider = TelemetryProviderName(json.string("provider")),
        metricName = TelemetryMetricName(json.string("metricName")),
        metricValue = json.double("metricValue"),
        severity = TelemetrySeverity.valueOf(json.string("severity")),
        baseUrl = json.stringOrNull("baseUrl")?.let(::TelemetryBaseUrl),
    )
}
