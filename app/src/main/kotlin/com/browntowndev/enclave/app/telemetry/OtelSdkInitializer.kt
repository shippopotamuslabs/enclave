package com.browntowndev.enclave.app.telemetry

import android.content.Context
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenCache
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.otlpProxyBaseUrl
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import dagger.hilt.android.qualifiers.ApplicationContext
import io.opentelemetry.android.Incubating
import io.opentelemetry.android.agent.OpenTelemetryRumInitializer
import io.opentelemetry.api.GlobalOpenTelemetry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.trace.samplers.Sampler
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration.Companion.seconds
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Initializes the official OpenTelemetry Android SDK (ENC-313) with its
 * OTLP/HTTP exporters aimed at the ENC-482 `otelProxy` function from the
 * start — there is no direct-to-Grafana configuration anywhere.
 *
 * The proxy holds the Grafana key server-side; the only credential on the
 * wire is the signed-in user's Firebase ID token, supplied per export from
 * [FirebaseIdTokenCache]. The fast path is a non-blocking cached read.
 * Only an export that may carry the header waits: a signed-in user with
 * a missing token, a token expiring within the skew window, or a
 * Checking/Error entitlement state joins the cache's one in-flight
 * forced refresh, bounded by a timeout inside the cache (ENC-1334).
 * Gate and entitlement are re-read after that wait, so an opt-out or
 * entitlement flip during the wait withholds the header. On refresh
 * failure or timeout the previous cached header (possibly expired),
 * or no header when the cache is empty, is all the supplier can
 * return: headers only, then the proxy answers 401 and the SDK disk
 * buffer retries on a later export. Disk buffering is the SDK-side
 * delivery buffer behind the app's Room outbox.
 *
 * The cloudfunctions.net alias is used because the canonical Gen 2
 * *.a.run.app host contains a deploy-assigned hash suffix that cannot be
 * derived client-side; the alias was live-probed on 2026-12-09 to serve
 * POSTs directly (HTTP 200, no redirect) for this function shape.
 *
 * Automatic RUM instrumentations stay disabled: outcome telemetry is
 * emitted explicitly by the app's telemetry pipeline (outer layers only),
 * and exception capture remains Crashlytics per the emission canon.
 * Tracing is enabled for explicit `Telemetry.trace` spans only (ENC-1294):
 * finished spans persist through the same SDK disk buffer and export to
 * the proxy `/v1/traces` path under the same consent/entitlement header
 * gate as logs and metrics. Sampling is head-based at the client
 * ([Sampler.alwaysOn]); the proxy does not sample. Every signal carries
 * the single [TELEMETRY_SERVICE_NAME] `service.name` resource value so
 * Tempo traces correlate with Loki logs by service and trace id.
 */
@Singleton
class OtelSdkInitializer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val tokenCache: FirebaseIdTokenCache,
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
        private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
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
                        configureServiceNameAndSampling()
                        httpExport {
                            baseUrl = otlpProxyBaseUrl(projectId)
                            headerSupplier { exportHeaders() }
                        }
                        diskBuffering {
                            enabled(true)
                            // Buffered records for all signals are read back
                            // and exported on this period (SDK default 10s);
                            // 60s bounds the export request rate at source.
                            exportPeriod = 60.seconds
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
                DebugLog.i(TAG, "OpenTelemetry SDK initialized and registered globally")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DebugLog.w(
                    TAG,
                    "OpenTelemetry SDK init failed: ${TelemetryPiiScrubber.scrub(error.message).orEmpty()}",
                )
            }
        }

        private fun exportHeaders(): Map<String, String> {
            val gateEnabled = errorTrackingGate.isAutomaticErrorTrackingEnabled()
            val entitlement = observeEntitlementStateUseCase().value
            // Only an export that will actually carry the header may
            // wait on a forced refresh (ENC-1334); withheld exports
            // keep the cached-read diagnostic.
            val authHeader =
                if (willAttachExportHeader(gateEnabled, entitlement)) {
                    tokenCache.authorizationHeaderForExport()
                } else {
                    tokenCache.authorizationHeader()
                }
            // Re-read after the possible wait: an opt-out or entitlement
            // flip during a forced refresh must withhold the header.
            val freshGateEnabled = errorTrackingGate.isAutomaticErrorTrackingEnabled()
            val freshEntitlement = observeEntitlementStateUseCase().value
            val decision =
                resolveExportHeaders(
                    gateEnabled = freshGateEnabled,
                    entitlement = freshEntitlement,
                    authorizationHeader = authHeader,
                )
            val formatted = decision.formatForLog()
            if (formatted != lastHeaderDecision) {
                lastHeaderDecision = formatted
                if (decision.headers.isEmpty()) {
                    DebugLog.w(TAG, "OTLP export header decision=$formatted")
                } else {
                    DebugLog.i(TAG, "OTLP export header decision=$formatted")
                }
            }
            return decision.headers
        }

        companion object {
            private const val TAG = "OtelSdkInitializer"
        }
    }

/** The single `service.name` value stamped on every exported signal. */
internal const val TELEMETRY_SERVICE_NAME = "enclave"

@OptIn(Incubating::class)
private fun io.opentelemetry.android.agent.dsl.OpenTelemetryConfiguration.configureServiceNameAndSampling() {
    resource {
        putAll(telemetryServiceNameAttributes())
    }
    sampler {
        trace { Sampler.alwaysOn() }
    }
}

internal fun telemetryServiceNameAttributes(): Attributes =
    Attributes.of(AttributeKey.stringKey("service.name"), TELEMETRY_SERVICE_NAME)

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

/** True when an export may carry the Authorization header at all. */
internal fun willAttachExportHeader(
    gateEnabled: Boolean,
    entitlement: EntitlementState,
): Boolean = gateEnabled && entitlement !is EntitlementState.NotEntitled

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
        !willAttachExportHeader(gateEnabled, entitlement) ->
            if (!gateEnabled) {
                OtelExportHeaderDecision(emptyMap(), OtelExportHeaderReason.GATE_OFF, label, tokenCached)
            } else {
                OtelExportHeaderDecision(emptyMap(), OtelExportHeaderReason.NOT_ENTITLED, label, tokenCached)
            }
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
