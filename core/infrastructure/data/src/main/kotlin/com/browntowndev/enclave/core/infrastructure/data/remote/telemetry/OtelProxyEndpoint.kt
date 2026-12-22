package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.core.infrastructure.data.cloudFunctionsUrl

/**
 * Derives the Gen 2 `otelProxy` function base URL for [projectId] (ENC-482).
 * The project id comes from the Firebase app config already shipped with the
 * APK (`google-services.json`); it is not a credential. The OpenTelemetry
 * exporter appends `/v1/logs`, `/v1/metrics`, etc. to this base (ENC-313).
 */
fun otlpProxyBaseUrl(projectId: String): String = cloudFunctionsUrl(projectId, "otelProxy")
