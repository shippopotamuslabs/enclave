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
import com.google.firebase.FirebaseApp
import dagger.hilt.android.qualifiers.ApplicationContext
import io.opentelemetry.android.Incubating
import io.opentelemetry.android.agent.OpenTelemetryRumInitializer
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
        @OptIn(Incubating::class)
        fun initialize() {
            FirebaseAvailability.ensureFirebaseApp(context)
            if (!FirebaseAvailability.isConfigBacked(context)) {
                return
            }
            val projectId = FirebaseApp.getInstance().options.projectId.orEmpty()
            if (projectId.isBlank()) {
                return
            }
            try {
                OpenTelemetryRumInitializer.initialize(context) {
                    disableTracing()
                    httpExport {
                        baseUrl = otlpProxyBaseUrl(projectId)
                        headerSupplier {
                            // Consent/entitlement gate at export time: records the SDK
                            // buffered while opted in are not delivered while opted out
                            // or not entitled (the proxy would reject them anyway).
                            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled() ||
                                observeEntitlementStateUseCase().value is EntitlementState.NotEntitled
                            ) {
                                emptyMap()
                            } else {
                                tokenCache.authorizationHeader()?.let { mapOf("Authorization" to it) } ?: emptyMap()
                            }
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
