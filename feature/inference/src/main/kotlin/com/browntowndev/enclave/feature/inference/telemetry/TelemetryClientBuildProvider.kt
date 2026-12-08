package com.browntowndev.enclave.feature.inference.telemetry

import com.browntowndev.enclave.domain.model.telemetry.TelemetryClientBuild
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TelemetryClientBuildProvider
    @Inject
    constructor(
        private val clientBuild: TelemetryClientBuild,
    ) {
        fun current(): TelemetryClientBuild = clientBuild
    }

const val TELEMETRY_SCHEMA_VERSION = 1
