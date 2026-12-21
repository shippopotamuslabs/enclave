package com.browntowndev.enclave.app.telemetry

import android.content.Context
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenCache
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.otlpProxyBaseUrl
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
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
        private val errorTrackingGate: AutomaticErrorTrackingGate,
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
                                val (headers, decision) =
                                    resolveExportHeaders(
                                        gateEnabled = gateEnabled,
                                        entitlement = entitlement,
                                        authorizationHeader = authHeader,
                                    )
                                if (decision != lastHeaderDecision) {
                                    lastHeaderDecision = decision
                                    if (headers.isEmpty()) {
                                        loggingPort.warning(TAG, "OTLP export header decision=$decision")
                                    } else {
                                        loggingPort.info(TAG, "OTLP export header decision=$decision")
                                    }
                                }
                                headers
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

/**
 * Pure consent/entitlement/token decision for the OTLP header supplier.
 * Returns the headers map alongside a bounded, token-free diagnostic code
 * (`gate_off`, `not_entitled`, `cache_empty`, or `token_attached`).
 */
internal fun resolveExportHeaders(
    gateEnabled: Boolean,
    entitlement: EntitlementState,
    authorizationHeader: String?,
): Pair<Map<String, String>, String> {
    val entitlementClass = entitlement::class.simpleName ?: "Unknown"
    val tokenCached = authorizationHeader != null
    return when {
        !gateEnabled ->
            emptyMap<String, String>() to "gate_off(entitlement=$entitlementClass,tokenCached=$tokenCached)"
        entitlement is EntitlementState.NotEntitled ->
            emptyMap<String, String>() to "not_entitled(entitlement=$entitlementClass,tokenCached=$tokenCached)"
        authorizationHeader == null ->
            emptyMap<String, String>() to "cache_empty(entitlement=$entitlementClass,tokenCached=false)"
        else ->
            mapOf("Authorization" to authorizationHeader) to "token_attached(entitlement=$entitlementClass,tokenCached=true)"
    }
}
