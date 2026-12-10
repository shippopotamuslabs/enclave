package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.telemetry.TelemetryClientBuild
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.ProviderCostEstimator
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.ProviderTelemetryNormalizer
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.SavedApiModelPricingEstimator
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TELEMETRY_SCHEMA_VERSION
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TelemetryClientBuildProvider

internal fun testInferenceTelemetrySupport(): InferenceTelemetrySupport =
    InferenceTelemetrySupport(
        normalizer = ProviderTelemetryNormalizer(ProviderCostEstimator(SavedApiModelPricingEstimator())),
        clientBuildProvider = TelemetryClientBuildProvider(testTelemetryClientBuild()),
    )

internal fun testTelemetryClientBuild(): TelemetryClientBuild =
    TelemetryClientBuild(
        appVersionName = "test",
        appVersionCode = 1L,
        telemetrySchemaVersion = TELEMETRY_SCHEMA_VERSION,
    )
