package com.browntowndev.enclave.app.telemetry

import android.content.Context
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenCache
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.otlpProxyBaseUrl
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import dagger.hilt.android.qualifiers.ApplicationContext
import io.opentelemetry.android.Incubating
import io.opentelemetry.android.agent.OpenTelemetryRumInitializer
import io.opentelemetry.api.GlobalOpenTelemetry
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Initializes the official OpenTelemetry Android SDK (ENC-313) with its
 * OTLP/HTTP exporters aimed at the ENC-482 `otelProxy` function from the
 * start — there is no direct-to-Grafana configuration anywhere.
 *
 * The proxy holds the Grafana key server-side; the only credential on the
 * wire is the signed-in user's Firebase ID token, supplied per export from
 * [FirebaseIdTokenCache] (non-blocking cached read, as the supplier
 * contract requires). Disk buffering is the SDK-side delivery buffer
 * behind the app's Room outbox.
 *
 * The cloudfunctions.net alias is used because the canonical Gen 2
 * *.a.run.app host contains a deploy-assigned hash suffix that cannot be
 * derived client-side; the alias was live-probed on 2026-12-09 to serve
 * POSTs directly (HTTP 200, no redirect) for this function shape.
 *
 * Automatic RUM instrumentations stay disabled: outcome telemetry is
 * emitted explicitly by the app's telemetry pipeline (outer layers only),
 * exception capture remains Crashlytics per the emission canon, and
 * traces are a non-goal for now.
 */
@Singleton
class OtelSdkInitializer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val tokenCache: FirebaseIdTokenCache,
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
        private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        @InternalTelemetryLogging private val loggingPort: LocalLoggingPort,
    ) {
        @Volatile
        private var lastHeaderDecision: String? = null

        @OptIn(Incubating::class)
        fun initialize() {
            FirebaseAvailability.ensureFirebaseApp(context)
            if (!FirebaseAvailability.isConfigBacked(context)) {
                return
            }
            val projectId = FirebaseAvailability.configBackedProjectId(context) ?: return
            try {
                val rum =
                    OpenTelemetryRumInitializer.initialize(context) {
                        disableTracing()
                        httpExport {
                            baseUrl = otlpProxyBaseUrl(projectId)
                            headerSupplier {
                                val gateEnabled = errorTrackingGate.isAutomaticErrorTrackingEnabled()
                                val entitlement = observeEntitlementStateUseCase().value
                                val authHeader = tokenCache.authorizationHeader()
                                val decision =
                                    resolveExportHeaders(
                                        gateEnabled = gateEnabled,
                                        entitlement = entitlement,
                                        authorizationHeader = authHeader,
                                    )
                                val formatted = decision.formatForLog()
                                if (formatted != lastHeaderDecision) {
                                    lastHeaderDecision = formatted
                                    if (decision.headers.isEmpty()) {
                                        loggingPort.warning(TAG, "OTLP export header decision=$formatted")
                                    } else {
                                        loggingPort.info(TAG, "OTLP export header decision=$formatted")
                                    }
                                }
                                decision.headers
                            }
                        }
                        diskBuffering {
                            enabled(true)
                        }
                        instrumentations {
                            activity { enabled(false) }
                            fragment { enabled(false) }
                            crashReporter { enabled(false) }
                            anrReporter { enabled(false) }
                            slowRenderingReporter { enabled(false) }
                            networkMonitoring { enabled(false) }
                            screenOrientation { enabled(false) }
                        }
                    }
                // ENC-1128: OpenTelemetryRumBuilder.build() calls
                // OpenTelemetrySdkBuilder.build(), NOT buildAndRegisterGlobal().
                // Without this call, GlobalOpenTelemetry.get() in
                // OtelTelemetryEmitter stays a no-op and zero app logs/metrics
                // ever reach the exporter.
                GlobalOpenTelemetry.set(rum.openTelemetry)
                loggingPort.info(TAG, "OpenTelemetry SDK initialized and registered globally")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                loggingPort.warning(
                    TAG,
                    "OpenTelemetry SDK init failed: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
            }
        }

        companion object {
            private const val TAG = "OtelSdkInitializer"
        }
    }

internal enum class OtelExportHeaderReason(
    val code: String,
) {
    GATE_OFF("gate_off"),
    NOT_ENTITLED("not_entitled"),
    CACHE_EMPTY("cache_empty"),
    TOKEN_ATTACHED("token_attached"),
}

internal data class OtelExportHeaderDecision(
    val headers: Map<String, String>,
    val reason: OtelExportHeaderReason,
    val entitlementLabel: String,
    val tokenCached: Boolean,
) {
    fun formatForLog(): String = "${reason.code}(entitlement=$entitlementLabel,tokenCached=$tokenCached)"
}

private fun entitlementLabelOf(entitlement: EntitlementState): String =
    when (entitlement) {
        is EntitlementState.Entitled -> "Entitled"
        EntitlementState.NotEntitled -> "NotEntitled"
        EntitlementState.Checking -> "Checking"
        EntitlementState.Error -> "Error"
        EntitlementState.SignedOut -> "SignedOut"
    }

/**
 * Pure consent/entitlement/token decision for the OTLP header supplier.
 * Returns the headers map alongside a structured, token-free diagnostic decision.
 */
internal fun resolveExportHeaders(
    gateEnabled: Boolean,
    entitlement: EntitlementState,
    authorizationHeader: String?,
): OtelExportHeaderDecision {
    val label = entitlementLabelOf(entitlement)
    val tokenCached = authorizationHeader != null
    return when {
        !gateEnabled ->
            OtelExportHeaderDecision(emptyMap(), OtelExportHeaderReason.GATE_OFF, label, tokenCached)
        entitlement is EntitlementState.NotEntitled ->
            OtelExportHeaderDecision(emptyMap(), OtelExportHeaderReason.NOT_ENTITLED, label, tokenCached)
        authorizationHeader == null ->
            OtelExportHeaderDecision(emptyMap(), OtelExportHeaderReason.CACHE_EMPTY, label, false)
        else ->
            OtelExportHeaderDecision(
                mapOf("Authorization" to authorizationHeader),
                OtelExportHeaderReason.TOKEN_ATTACHED,
                label,
                true,
            )
    }
}
