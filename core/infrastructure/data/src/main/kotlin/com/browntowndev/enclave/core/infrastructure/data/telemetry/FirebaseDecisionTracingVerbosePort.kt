package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.DecisionTracingVerbosePort
import com.browntowndev.enclave.core.infrastructure.data.R
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import javax.inject.Inject
import javax.inject.Singleton

/** Remote Config parameter name for verbose decision tracing (ENC-1354). */
internal const val DECISION_TRACING_VERBOSE_RC_PARAM = "decision_tracing_verbose"

/**
 * Firebase Remote Config-backed [DecisionTracingVerbosePort]
 * (ENC-1354), mirroring `FirebaseProvidedModelsRemoteConfig`: bundled
 * defaults seed the value until/unless a fetch activates a remote one.
 * The flag gates only verbose trace emission, never behavior.
 */
@Singleton
class FirebaseDecisionTracingVerbosePort
    @Inject
    constructor(
        private val remoteConfig: FirebaseRemoteConfig,
    ) : DecisionTracingVerbosePort {
        init {
            runCatching { remoteConfig.setDefaultsAsync(R.xml.remote_config_defaults) }
            // Fire-and-forget (ENC-1354 correction): a remote value lands
            // on a later read; unawaited Task failures stay silent here.
            runCatching { remoteConfig.fetchAndActivate() }
        }

        override fun isVerboseEnabled(): Boolean =
            runCatching { remoteConfig.getBoolean(DECISION_TRACING_VERBOSE_RC_PARAM) }.getOrDefault(false)
    }
