package com.browntowndev.enclave.feature.inference

import com.browntowndev.enclave.domain.model.telemetry.TelemetryClientBuild
import com.browntowndev.enclave.feature.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.feature.inference.telemetry.ProviderCostEstimator
import com.browntowndev.enclave.feature.inference.telemetry.ProviderTelemetryNormalizer
import com.browntowndev.enclave.feature.inference.telemetry.SavedApiModelPricingEstimator
import com.browntowndev.enclave.feature.inference.telemetry.TELEMETRY_SCHEMA_VERSION
import com.browntowndev.enclave.feature.inference.telemetry.TelemetryClientBuildProvider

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
